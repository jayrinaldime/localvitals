"""SQLAlchemy 2.x ORM table classes (v2 multi-user schema) — portable across SQLite & PostgreSQL."""

from __future__ import annotations

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    Float,
    ForeignKey,
    Index,
    Integer,
    LargeBinary,
    String,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship

SCHEMA_VERSION = 3


class Base(DeclarativeBase):
    """Base class for all shared watch ORM models."""


class SchemaMigration(Base):
    """Tracks applied schema versions so services fail fast on unmigrated databases."""

    __tablename__ = "schema_migrations"

    version: Mapped[int] = mapped_column(Integer, primary_key=True)
    name: Mapped[str] = mapped_column(String(128), nullable=False)
    applied_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    checksum: Mapped[str | None] = mapped_column(String(64), nullable=True)


class User(Base):
    """User profile owning health telemetry, derived energy scores, and daily notes."""

    __tablename__ = "users"
    __table_args__ = (
        CheckConstraint("unit_system IN ('metric', 'imperial')", name="ck_users_unit_system"),
        CheckConstraint(
            "weight_unit IS NULL OR weight_unit IN ('kg', 'lb')", name="ck_users_weight_unit"
        ),
        CheckConstraint(
            "height_unit IS NULL OR height_unit IN ('cm', 'ft_in')", name="ck_users_height_unit"
        ),
        CheckConstraint(
            "tape_unit IS NULL OR tape_unit IN ('cm', 'in')", name="ck_users_tape_unit"
        ),
        CheckConstraint(
            "merge_strategy IN ('max', 'priority', 'average')", name="ck_users_merge_strategy"
        ),
        CheckConstraint("is_default IN (0, 1)", name="ck_users_is_default"),
        Index(
            "uq_users_one_default",
            "is_default",
            unique=True,
            sqlite_where=text("is_default = 1"),
            postgresql_where=text("is_default = 1"),
        ),
    )

    user_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    slug: Mapped[str] = mapped_column(String(64), unique=True, nullable=False)
    display_name: Mapped[str] = mapped_column(String(128), nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), nullable=False, default="UTC")
    unit_system: Mapped[str] = mapped_column(String(16), nullable=False, default="metric")
    weight_unit: Mapped[str | None] = mapped_column(String(8), nullable=True)
    height_unit: Mapped[str | None] = mapped_column(String(8), nullable=True)
    tape_unit: Mapped[str | None] = mapped_column(String(8), nullable=True)
    merge_strategy: Mapped[str] = mapped_column(String(24), nullable=False, default="max")
    birth_year: Mapped[int | None] = mapped_column(Integer, nullable=True)
    birth_date: Mapped[str | None] = mapped_column(String(10), nullable=True)
    sex: Mapped[str | None] = mapped_column(String(16), nullable=True)
    height_cm: Mapped[float | None] = mapped_column(Float, nullable=True)
    avatar_path: Mapped[str | None] = mapped_column(String(256), nullable=True)
    avatar_updated_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    is_default: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class Device(Base):
    __tablename__ = "devices"
    __table_args__ = (
        CheckConstraint("is_archived IN (0, 1)", name="ck_devices_is_archived"),
        CheckConstraint("device_type IN ('watch', 'ble_scale')", name="ck_devices_device_type"),
    )

    device_mac: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str | None] = mapped_column(String(128), nullable=True)
    device_type: Mapped[str] = mapped_column(String(24), nullable=False, default="watch")
    driver_id: Mapped[str | None] = mapped_column(String(48), nullable=True)
    os_ble_address: Mapped[str | None] = mapped_column(String(64), nullable=True)
    firmware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    hardware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    cap_primary_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    cap_extended_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    capabilities_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    config_schema_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    sync_interval_minutes: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_gdsp_cursors_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_archived: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    first_seen_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    last_seen_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class DeviceAssignment(Base):
    """Tracks physical watch ownership over time with at most one active owner per watch."""

    __tablename__ = "device_assignments"
    __table_args__ = (
        CheckConstraint("is_active IN (0, 1)", name="ck_device_assignments_is_active"),
        CheckConstraint(
            "(is_active = 1 AND unassigned_at_utc IS NULL) "
            "OR (is_active = 0 AND unassigned_at_utc IS NOT NULL)",
            name="ck_device_assignments_active_consistency",
        ),
        Index(
            "uq_device_assignments_one_active",
            "device_mac",
            unique=True,
            sqlite_where=text("is_active = 1"),
            postgresql_where=text("is_active = 1"),
        ),
        Index("ix_device_assignments_user_active", "user_id", "is_active"),
    )

    assignment_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), nullable=False
    )
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False
    )
    label: Mapped[str | None] = mapped_column(String(64), nullable=True)
    priority: Mapped[int] = mapped_column(Integer, nullable=False, default=100)
    preferred_roles_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    assigned_at_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    unassigned_at_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    is_active: Mapped[int] = mapped_column(Integer, nullable=False, default=1)


class DeviceConfig(Base):
    __tablename__ = "device_configs"

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    config_key: Mapped[str] = mapped_column(String(64), primary_key=True)
    config_json: Mapped[str] = mapped_column(Text, nullable=False)
    raw_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class DesiredDeviceConfig(Base):
    """User-desired watch sensor configs reconciled by SyncEngine on each BLE sync."""

    __tablename__ = "desired_device_configs"

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    config_key: Mapped[str] = mapped_column(String(64), primary_key=True)
    config_json: Mapped[str] = mapped_column(Text, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    applied_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SyncRun(Base):
    __tablename__ = "sync_runs"
    __table_args__ = (
        CheckConstraint(
            "status IN ('running', 'completed', 'partial', 'failed')",
            name="ck_sync_runs_status",
        ),
    )

    run_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), nullable=False, index=True
    )
    user_id: Mapped[int | None] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="SET NULL"), nullable=True, index=True
    )
    assignment_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("device_assignments.assignment_id", ondelete="SET NULL"),
        nullable=True,
    )
    started_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    finished_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    lookback_days: Mapped[int] = mapped_column(Integer, nullable=False)
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)

    domain_logs: Mapped[list[SyncDomainLog]] = relationship(
        back_populates="sync_run", cascade="all, delete-orphan"
    )


class SyncDomainLog(Base):
    __tablename__ = "sync_domain_logs"

    run_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("sync_runs.run_id", ondelete="CASCADE"), primary_key=True
    )
    domain: Mapped[str] = mapped_column(String(32), primary_key=True)
    fetched_raw: Mapped[int] = mapped_column(Integer, nullable=False)
    valid_records: Mapped[int] = mapped_column(Integer, nullable=False)
    skipped_invalid: Mapped[int] = mapped_column(Integer, nullable=False)
    inserted: Mapped[int] = mapped_column(Integer, nullable=False)
    updated: Mapped[int] = mapped_column(Integer, nullable=False)
    unchanged: Mapped[int] = mapped_column(Integer, nullable=False)
    payload_sha256: Mapped[str | None] = mapped_column(String(64), nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)

    sync_run: Mapped[SyncRun] = relationship(back_populates="domain_logs")


class RawSyncPayload(Base):
    __tablename__ = "raw_sync_payloads"

    payload_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    run_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("sync_runs.run_id", ondelete="CASCADE"), nullable=False, index=True
    )
    domain: Mapped[str] = mapped_column(String(32), nullable=False)
    day_offset: Mapped[int | None] = mapped_column(Integer, nullable=True)
    cmd_hex: Mapped[str] = mapped_column(String(16), nullable=False)
    raw_hex: Mapped[str] = mapped_column(Text, nullable=False)
    sha256: Mapped[str] = mapped_column(String(64), nullable=False)


class HeartRate5m(Base):
    __tablename__ = "heart_rate_5m"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 287", name="ck_hr5m_slot"),
        CheckConstraint("bpm BETWEEN 30 AND 240", name="ck_hr5m_bpm"),
        Index("ix_hr5m_user_date_slot", "user_id", "local_date", "slot_index"),
        Index("ix_hr5m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    bpm: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class Activity15m(Base):
    __tablename__ = "activity_15m"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 95", name="ck_act15m_slot"),
        CheckConstraint(
            "steps >= 0 AND calories >= 0 AND distance_m >= 0", name="ck_act15m_nonneg"
        ),
        Index("ix_act15m_user_date_slot", "user_id", "local_date", "slot_index"),
        Index("ix_act15m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    steps: Mapped[int] = mapped_column(Integer, nullable=False)
    calories: Mapped[int] = mapped_column(Integer, nullable=False)
    distance_m: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class DailyActivitySummary(Base):
    __tablename__ = "daily_activity_summary"
    __table_args__ = (Index("ix_daily_act_user_date", "user_id", "local_date"),)

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    total_steps: Mapped[int] = mapped_column(Integer, nullable=False)
    running_steps: Mapped[int] = mapped_column(Integer, nullable=False)
    calories: Mapped[int] = mapped_column(Integer, nullable=False)
    distance_m: Mapped[int] = mapped_column(Integer, nullable=False)
    active_seconds: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SpO2Hourly(Base):
    __tablename__ = "spo2_hourly"
    __table_args__ = (
        CheckConstraint("hour_index BETWEEN 0 AND 23", name="ck_spo2_hour"),
        CheckConstraint("min_spo2 BETWEEN 70 AND 100", name="ck_spo2_min"),
        CheckConstraint("max_spo2 BETWEEN 70 AND 100", name="ck_spo2_max"),
        Index("ix_spo2_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    hour_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    min_spo2: Mapped[int] = mapped_column(Integer, nullable=False)
    max_spo2: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class Stress30m(Base):
    __tablename__ = "stress_30m"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 47", name="ck_stress_slot"),
        CheckConstraint("stress_value BETWEEN 1 AND 100", name="ck_stress_val"),
        Index("ix_stress_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    stress_value: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class HRV30m(Base):
    __tablename__ = "hrv_30m"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 47", name="ck_hrv_slot"),
        CheckConstraint("hrv_ms BETWEEN 1 AND 255", name="ck_hrv_val"),
        Index("ix_hrv_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    hrv_ms: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SleepSession(Base):
    __tablename__ = "sleep_sessions"
    __table_args__ = (
        UniqueConstraint(
            "user_id",
            "source_device_mac",
            "is_nap",
            "start_ts_utc",
            name="uq_sleep_session_natural",
        ),
        CheckConstraint("is_nap IN (0, 1)", name="ck_sleep_is_nap"),
        Index("ix_sleep_user_date", "user_id", "local_date"),
    )

    session_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), nullable=False
    )
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    is_nap: Mapped[int] = mapped_column(Integer, nullable=False)
    start_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    end_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    total_min: Mapped[int] = mapped_column(Integer, nullable=False)
    deep_min: Mapped[int] = mapped_column(Integer, nullable=False)
    light_min: Mapped[int] = mapped_column(Integer, nullable=False)
    rem_min: Mapped[int] = mapped_column(Integer, nullable=False)
    awake_min: Mapped[int] = mapped_column(Integer, nullable=False)
    protocol_version: Mapped[str] = mapped_column(String(32), nullable=False)
    segments_sha256: Mapped[str] = mapped_column(String(64), nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)

    segments: Mapped[list[SleepSegment]] = relationship(
        back_populates="session", cascade="all, delete-orphan", order_by="SleepSegment.seq_index"
    )


class SleepSegment(Base):
    __tablename__ = "sleep_segments"

    session_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("sleep_sessions.session_id", ondelete="CASCADE"), primary_key=True
    )
    seq_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    stage: Mapped[str] = mapped_column(String(16), nullable=False)
    raw_stage_code: Mapped[int] = mapped_column(Integer, nullable=False)
    start_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    duration_min: Mapped[int] = mapped_column(Integer, nullable=False)

    session: Mapped[SleepSession] = relationship(back_populates="segments")


class PointMeasurement(Base):
    __tablename__ = "point_measurements"
    __table_args__ = (
        CheckConstraint(
            "metric_type IN ('hr', 'spo2', 'stress', 'hrv')", name="ck_point_metric_type"
        ),
        CheckConstraint(
            "source IN ('manual_history', 'live_ble', 'push_alert')", name="ck_point_source"
        ),
        Index("ix_point_user_metric_ts", "user_id", "metric_type", "measured_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    metric_type: Mapped[str] = mapped_column(String(16), primary_key=True)
    measured_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    source: Mapped[str] = mapped_column(String(24), primary_key=True)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    value: Mapped[float] = mapped_column(Float, nullable=False)
    sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BatteryReading(Base):
    __tablename__ = "battery_readings"
    __table_args__ = (
        CheckConstraint("level_pct BETWEEN 0 AND 100", name="ck_battery_pct"),
        CheckConstraint("is_charging IN (0, 1)", name="ck_battery_charging"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    recorded_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    level_pct: Mapped[int] = mapped_column(Integer, nullable=False)
    is_charging: Mapped[int] = mapped_column(Integer, nullable=False)
    source: Mapped[str] = mapped_column(String(16), nullable=False)


class DeviceAlert(Base):
    __tablename__ = "device_alerts"

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    alert_type: Mapped[str] = mapped_column(String(32), primary_key=True)
    triggered_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    value: Mapped[float | None] = mapped_column(Float, nullable=True)
    message: Mapped[str] = mapped_column(Text, nullable=False)


class EnergyScore5m(Base):
    __tablename__ = "energy_scores_5m"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 287", name="ck_energy_slot"),
        CheckConstraint("score BETWEEN 1 AND 100", name="ck_energy_score"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    score: Mapped[int] = mapped_column(Integer, nullable=False)
    delta: Mapped[float] = mapped_column(Float, nullable=False)
    driver: Mapped[str] = mapped_column(String(64), nullable=False)
    computed_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class DailyNote(Base):
    """User-authored daily notes and ground-truth sleep clarifications."""

    __tablename__ = "daily_notes"
    __table_args__ = (
        CheckConstraint(
            "actual_sleep_quality IS NULL OR actual_sleep_quality BETWEEN 1 AND 5",
            name="ck_daily_notes_sleep_quality",
        ),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    actual_sleep_start: Mapped[str | None] = mapped_column(String(5), nullable=True)
    actual_sleep_end: Mapped[str | None] = mapped_column(String(5), nullable=True)
    actual_sleep_quality: Mapped[int | None] = mapped_column(Integer, nullable=True)
    nap_windows_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    tags_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyWeightLog(Base):
    """Dated body weight entries (canonical kg) owned by a user profile."""

    __tablename__ = "body_weight_logs"
    __table_args__ = (
        CheckConstraint("weight_kg > 0 AND weight_kg <= 500", name="ck_body_weight_kg"),
        CheckConstraint(
            "body_fat_pct IS NULL OR (body_fat_pct > 0 AND body_fat_pct < 100)",
            name="ck_body_weight_fat_pct",
        ),
        CheckConstraint(
            "source IN ('manual', 'ble_scale', 'import')", name="ck_body_weight_source"
        ),
        Index("ix_body_weight_user_date", "user_id", "local_date", "measured_ts_utc"),
        Index(
            "uq_body_weight_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
        Index(
            "uq_body_weight_scale_natural",
            "user_id",
            "source_device_mac",
            "measured_ts_utc",
            unique=True,
            sqlite_where=text("source_device_mac IS NOT NULL AND deleted_utc IS NULL"),
            postgresql_where=text("source_device_mac IS NOT NULL AND deleted_utc IS NULL"),
        ),
    )

    log_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    measured_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    weight_kg: Mapped[float] = mapped_column(Float, nullable=False)
    bmi: Mapped[float | None] = mapped_column(Float, nullable=True)
    body_fat_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    source_device_mac: Mapped[str | None] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), nullable=True
    )
    scale_slot_index: Mapped[int | None] = mapped_column(Integer, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyCompositionDetail(Base):
    """1:1 extended body composition metrics for BLE smart scale readings."""

    __tablename__ = "body_composition_details"

    log_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("body_weight_logs.log_id", ondelete="CASCADE"), primary_key=True
    )
    skeletal_muscle_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    visceral_fat_level: Mapped[float | None] = mapped_column(Float, nullable=True)
    bmr_kcal: Mapped[int | None] = mapped_column(Integer, nullable=True)
    body_age_years: Mapped[int | None] = mapped_column(Integer, nullable=True)
    subcutaneous_fat_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    skeletal_muscle_arms_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    skeletal_muscle_trunk_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    skeletal_muscle_legs_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    subcutaneous_fat_arms_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    subcutaneous_fat_trunk_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    subcutaneous_fat_legs_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    ratings_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    raw_payload_hex: Mapped[str | None] = mapped_column(String(128), nullable=True)


class ScaleSlotMapping(Base):
    """Maps a physical BLE scale user slot (1..4) to a LocalVitals user profile."""

    __tablename__ = "scale_slot_mappings"
    __table_args__ = (
        CheckConstraint("slot_index >= 1 AND slot_index <= 4", name="ck_scale_slot_index"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    user_id: Mapped[int | None] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="SET NULL"), nullable=True, index=True
    )
    ignore_before_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    profile_synced_hash: Mapped[str | None] = mapped_column(String(64), nullable=True)
    profile_synced_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class ScaleSyncSetting(Base):
    """Per-scale battery-saving sync cadence, cooldown, and daily attempt tracking."""

    __tablename__ = "scale_sync_settings"
    __table_args__ = (
        CheckConstraint("sync_interval_minutes >= 1", name="ck_scale_sync_interval"),
        CheckConstraint(
            "post_data_cooldown_minutes >= 0 AND post_data_cooldown_minutes <= 1440",
            name="ck_scale_post_data_cooldown",
        ),
        CheckConstraint("max_daily_attempts >= 1", name="ck_scale_max_daily_attempts"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    sync_interval_minutes: Mapped[int] = mapped_column(Integer, nullable=False, default=30)
    post_data_cooldown_minutes: Mapped[int] = mapped_column(Integer, nullable=False, default=240)
    max_daily_attempts: Mapped[int] = mapped_column(Integer, nullable=False, default=8)
    attempts_today_date: Mapped[str | None] = mapped_column(String(10), nullable=True)
    attempts_today_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    last_attempt_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_new_data_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    cooldown_until_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class BodyHeightLog(Base):
    """Dated body height entries (canonical cm) owned by a user profile."""

    __tablename__ = "body_height_logs"
    __table_args__ = (
        CheckConstraint("height_cm > 0 AND height_cm <= 300", name="ck_body_height_cm"),
        CheckConstraint("source IN ('manual', 'import')", name="ck_body_height_source"),
        Index("ix_body_height_user_date", "user_id", "local_date", "measured_ts_utc"),
        Index(
            "uq_body_height_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    log_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    measured_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    height_cm: Mapped[float] = mapped_column(Float, nullable=False)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyMeasurementSession(Base):
    """Dated body circumference check-in session (Renpho R-Y002 or manual)."""

    __tablename__ = "body_measurement_sessions"
    __table_args__ = (
        CheckConstraint(
            "source IN ('ble_tape_measure', 'manual')",
            name="ck_body_measurement_sessions_source",
        ),
        UniqueConstraint("user_id", "client_uuid", name="uq_body_measurement_sessions_user_uuid"),
        Index("ix_body_measurement_sessions_user_date", "user_id", "local_date"),
    )

    session_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    client_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    measured_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    source_device_mac: Mapped[str | None] = mapped_column(String(32), nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyMeasurement(Base):
    """Normalized body part circumference measurement (canonical cm) within a session."""

    __tablename__ = "body_measurements"
    __table_args__ = (
        CheckConstraint("value_cm > 0 AND value_cm <= 500", name="ck_body_measurements_value_cm"),
        CheckConstraint(
            "source IN ('ble_tape_measure', 'manual')",
            name="ck_body_measurements_source",
        ),
        CheckConstraint(
            "part_key IN ('neck', 'shoulder', 'right_arm', 'left_arm', 'chest', "
            "'waist', 'abdomen', 'hip', 'right_thigh', 'left_thigh', "
            "'right_calf', 'left_calf', 'custom_1', 'custom_2', 'custom_3', "
            "'custom_4', 'custom_5', 'custom_6')",
            name="ck_body_measurements_part_key",
        ),
        UniqueConstraint("user_id", "client_uuid", name="uq_body_measurements_user_uuid"),
        Index(
            "ix_body_measurements_user_session_part",
            "user_id",
            "session_client_uuid",
            "part_key",
        ),
    )

    measurement_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    client_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    session_client_uuid: Mapped[str] = mapped_column(String(36), nullable=False, index=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    part_key: Mapped[str] = mapped_column(String(32), nullable=False)
    value_cm: Mapped[float] = mapped_column(Float, nullable=False)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyTapeCustomPart(Base):
    """Per-profile custom body part labels for slots custom_1..custom_6."""

    __tablename__ = "body_tape_custom_parts"
    __table_args__ = (
        CheckConstraint(
            "slot_key IN ('custom_1', 'custom_2', 'custom_3', 'custom_4', 'custom_5', 'custom_6')",
            name="ck_body_tape_custom_parts_slot_key",
        ),
        UniqueConstraint("user_id", "client_uuid", name="uq_body_tape_custom_parts_user_uuid"),
        UniqueConstraint("user_id", "slot_key", name="uq_body_tape_custom_parts_user_slot"),
    )

    custom_part_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    client_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    slot_key: Mapped[str] = mapped_column(String(16), nullable=False)
    label: Mapped[str] = mapped_column(String(64), nullable=False)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class BodyTapePreset(Base):
    """Per-profile measurement filter presets (e.g. Arm Day, Core)."""

    __tablename__ = "body_tape_presets"
    __table_args__ = (
        UniqueConstraint("user_id", "client_uuid", name="uq_body_tape_presets_user_uuid"),
    )

    preset_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    client_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    name: Mapped[str] = mapped_column(String(64), nullable=False)
    part_keys_json: Mapped[str] = mapped_column(Text, nullable=False, default="[]")
    sort_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class MobileSyncClient(Base):
    """Registered mobile companion clients and their latest push/pull watermarks."""

    __tablename__ = "mobile_sync_clients"

    client_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    device_label: Mapped[str | None] = mapped_column(String(128), nullable=True)
    app_version: Mapped[str | None] = mapped_column(String(64), nullable=True)
    last_push_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_pull_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class FoodItem(Base):
    """Reusable food item in a user's personal or cached-scan nutrition catalog."""

    __tablename__ = "food_items"
    __table_args__ = (
        CheckConstraint("kcal >= 0", name="ck_food_items_kcal"),
        CheckConstraint(
            "serving_grams IS NULL OR serving_grams > 0", name="ck_food_items_serving_grams"
        ),
        CheckConstraint("protein_g IS NULL OR protein_g >= 0", name="ck_food_items_protein"),
        CheckConstraint("carbs_g IS NULL OR carbs_g >= 0", name="ck_food_items_carbs"),
        CheckConstraint("fat_g IS NULL OR fat_g >= 0", name="ck_food_items_fat"),
        CheckConstraint("fiber_g IS NULL OR fiber_g >= 0", name="ck_food_items_fiber"),
        CheckConstraint("sugar_g IS NULL OR sugar_g >= 0", name="ck_food_items_sugar"),
        CheckConstraint("sodium_mg IS NULL OR sodium_mg >= 0", name="ck_food_items_sodium"),
        CheckConstraint(
            "alcohol_kcal IS NULL OR alcohol_kcal >= 0", name="ck_food_items_alcohol_kcal"
        ),
        CheckConstraint("is_favorite IN (0, 1)", name="ck_food_items_is_favorite"),
        CheckConstraint(
            "source IN ('manual', 'open_food_facts', 'ocr', 'vision_ai')",
            name="ck_food_items_source",
        ),
        Index("ix_food_items_user_name", "user_id", "name"),
        Index("ix_food_items_user_barcode", "user_id", "barcode"),
        Index(
            "uq_food_items_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    food_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    name: Mapped[str] = mapped_column(String(200), nullable=False)
    brand: Mapped[str] = mapped_column(String(160), nullable=False, default="")
    barcode: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    serving_size_label: Mapped[str] = mapped_column(String(80), nullable=False, default="1 serving")
    serving_grams: Mapped[float | None] = mapped_column(Float, nullable=True)
    kcal: Mapped[float] = mapped_column(Float, nullable=False)
    protein_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    carbs_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    fat_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    fiber_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    sugar_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    sodium_mg: Mapped[float | None] = mapped_column(Float, nullable=True)
    alcohol_kcal: Mapped[float | None] = mapped_column(Float, nullable=True)
    is_favorite: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class MealCombo(Base):
    """Saved reusable multi-item meal combo or recipe."""

    __tablename__ = "meal_combos"
    __table_args__ = (
        CheckConstraint(
            "default_meal_type IS NULL OR default_meal_type IN "
            "('breakfast', 'lunch', 'dinner', 'snack', 'pre_workout', 'post_workout')",
            name="ck_meal_combos_meal_type",
        ),
        Index(
            "uq_meal_combos_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    combo_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    name: Mapped[str] = mapped_column(String(200), nullable=False)
    default_meal_type: Mapped[str | None] = mapped_column(String(24), nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class MealComboItem(Base):
    """Ingredient line item linking a MealCombo to a FoodItem."""

    __tablename__ = "meal_combo_items"
    __table_args__ = (
        CheckConstraint("quantity_mult > 0", name="ck_meal_combo_items_qty"),
        Index(
            "uq_meal_combo_items_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    combo_item_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    combo_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("meal_combos.combo_id", ondelete="CASCADE"), nullable=False, index=True
    )
    food_item_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("food_items.food_id", ondelete="CASCADE"), nullable=False, index=True
    )
    quantity_mult: Mapped[float] = mapped_column(Float, nullable=False, default=1.0)
    sort_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class NutritionGoal(Base):
    """Goal-aware daily calorie, macro, and hydration targets for a user profile."""

    __tablename__ = "nutrition_goals"
    __table_args__ = (
        CheckConstraint(
            "goal_type IN ('fat_loss', 'lean_bulk', 'recomp', 'maintenance', 'performance')",
            name="ck_nutrition_goals_goal_type",
        ),
        CheckConstraint(
            "target_body_fat_pct IS NULL OR "
            "(target_body_fat_pct > 0 AND target_body_fat_pct < 100)",
            name="ck_nutrition_goals_bf_pct",
        ),
        CheckConstraint("target_kcal > 0", name="ck_nutrition_goals_kcal"),
        CheckConstraint("target_protein_g >= 0", name="ck_nutrition_goals_protein"),
        CheckConstraint(
            "workout_eatback_pct >= 0 AND workout_eatback_pct <= 100",
            name="ck_nutrition_goals_eatback",
        ),
        CheckConstraint("water_goal_ml > 0", name="ck_nutrition_goals_water"),
        CheckConstraint("is_active IN (0, 1)", name="ck_nutrition_goals_is_active"),
        Index(
            "uq_nutrition_goals_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    goal_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    goal_type: Mapped[str] = mapped_column(String(24), nullable=False, default="maintenance")
    target_rate_kg_per_week: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    target_body_fat_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    target_kcal: Mapped[float] = mapped_column(Float, nullable=False)
    target_protein_g: Mapped[float] = mapped_column(Float, nullable=False)
    target_carbs_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    target_fat_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    workout_eatback_pct: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    water_goal_ml: Mapped[int] = mapped_column(Integer, nullable=False, default=2000)
    is_active: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class MealEntry(Base):
    """Timestamped meal/food intake log entry owned by a user profile."""

    __tablename__ = "meal_entries"
    __table_args__ = (
        CheckConstraint(
            "meal_type IN "
            "('breakfast', 'lunch', 'dinner', 'snack', 'pre_workout', 'post_workout')",
            name="ck_meal_entries_meal_type",
        ),
        CheckConstraint("quantity_mult > 0", name="ck_meal_entries_qty"),
        CheckConstraint("kcal >= 0", name="ck_meal_entries_kcal"),
        CheckConstraint("protein_g IS NULL OR protein_g >= 0", name="ck_meal_entries_protein"),
        CheckConstraint("carbs_g IS NULL OR carbs_g >= 0", name="ck_meal_entries_carbs"),
        CheckConstraint("fat_g IS NULL OR fat_g >= 0", name="ck_meal_entries_fat"),
        CheckConstraint("fiber_g IS NULL OR fiber_g >= 0", name="ck_meal_entries_fiber"),
        CheckConstraint("sugar_g IS NULL OR sugar_g >= 0", name="ck_meal_entries_sugar"),
        CheckConstraint("sodium_mg IS NULL OR sodium_mg >= 0", name="ck_meal_entries_sodium"),
        CheckConstraint(
            "alcohol_kcal IS NULL OR alcohol_kcal >= 0", name="ck_meal_entries_alcohol_kcal"
        ),
        CheckConstraint(
            "source IN ('manual', 'open_food_facts', 'ocr', 'vision_ai')",
            name="ck_meal_entries_source",
        ),
        Index("ix_meal_entries_user_date", "user_id", "local_date", "logged_ts_utc"),
        Index(
            "uq_meal_entries_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    entry_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    logged_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    meal_type: Mapped[str] = mapped_column(String(24), nullable=False, default="snack")
    food_item_id: Mapped[int | None] = mapped_column(
        Integer, ForeignKey("food_items.food_id", ondelete="SET NULL"), nullable=True, index=True
    )
    name: Mapped[str] = mapped_column(String(200), nullable=False)
    quantity_mult: Mapped[float] = mapped_column(Float, nullable=False, default=1.0)
    serving_label: Mapped[str] = mapped_column(String(80), nullable=False, default="1 serving")
    kcal: Mapped[float] = mapped_column(Float, nullable=False)
    protein_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    carbs_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    fat_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    fiber_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    sugar_g: Mapped[float | None] = mapped_column(Float, nullable=True)
    sodium_mg: Mapped[float | None] = mapped_column(Float, nullable=True)
    alcohol_kcal: Mapped[float | None] = mapped_column(Float, nullable=True)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class PendingMealPhoto(Base):
    """Queued meal photo (with optional multi-angle group & GPS) awaiting AI or manual logging."""

    __tablename__ = "pending_meal_photos"
    __table_args__ = (
        CheckConstraint(
            "meal_type IN "
            "('breakfast', 'lunch', 'dinner', 'snack', 'pre_workout', 'post_workout')",
            name="ck_pending_meal_photos_meal_type",
        ),
        CheckConstraint(
            "status IN ('pending', 'logged', 'dismissed')",
            name="ck_pending_meal_photos_status",
        ),
        Index("ix_pending_meal_photos_user_status", "user_id", "status", "captured_ts_utc"),
        Index("ix_pending_meal_photos_user_date", "user_id", "local_date", "captured_ts_utc"),
        Index("ix_pending_meal_photos_group", "user_id", "meal_group_uuid"),
        Index(
            "uq_pending_meal_photos_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
        ),
    )

    photo_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    meal_group_uuid: Mapped[str] = mapped_column(String(36), nullable=False)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    captured_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    meal_type: Mapped[str] = mapped_column(String(24), nullable=False, default="snack")
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    location_label: Mapped[str | None] = mapped_column(String(200), nullable=True)
    latitude: Mapped[float | None] = mapped_column(Float, nullable=True)
    longitude: Mapped[float | None] = mapped_column(Float, nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="pending")
    meal_entry_client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    has_image: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WaterLog(Base):
    """Timestamped hydration intake entry owned by a user profile."""

    __tablename__ = "water_logs"
    __table_args__ = (
        CheckConstraint("amount_ml > 0 AND amount_ml <= 10000", name="ck_water_logs_amount_ml"),
        Index("ix_water_logs_user_date", "user_id", "local_date", "logged_ts_utc"),
        Index(
            "uq_water_logs_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    water_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    logged_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    amount_ml: Mapped[int] = mapped_column(Integer, nullable=False)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutExercise(Base):
    """Reusable exercise/machine catalog entry owned by a user profile."""

    __tablename__ = "workout_exercises"
    __table_args__ = (
        CheckConstraint(
            "weight_basis IN ('total', 'per_hand', 'bodyweight')",
            name="ck_workout_exercises_weight_basis",
        ),
        CheckConstraint("is_archived IN (0, 1)", name="ck_workout_exercises_is_archived"),
        Index("ix_workout_exercises_user_name", "user_id", "name"),
        Index(
            "uq_workout_exercises_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    exercise_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    name: Mapped[str] = mapped_column(String(200), nullable=False)
    muscle_group: Mapped[str] = mapped_column(String(40), nullable=False)
    target_muscle: Mapped[str | None] = mapped_column(String(64), nullable=True)
    equipment_type: Mapped[str] = mapped_column(String(40), nullable=False, default="machine")
    weight_basis: Mapped[str] = mapped_column(String(24), nullable=False, default="total")
    machine_notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    form_cues: Mapped[str] = mapped_column(Text, nullable=False, default="")
    demo_video_url: Mapped[str | None] = mapped_column(String(500), nullable=True)
    is_archived: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutPlan(Base):
    """Saved workout template/split owned by a user profile."""

    __tablename__ = "workout_plans"
    __table_args__ = (
        CheckConstraint(
            "workout_type IN ('cardio', 'strength', 'mixed')",
            name="ck_workout_plans_workout_type",
        ),
        CheckConstraint(
            "goal IN ('strength', 'hypertrophy', 'fat_loss', 'endurance', 'general_fitness')",
            name="ck_workout_plans_goal",
        ),
        CheckConstraint("source IN ('manual', 'ai_generated')", name="ck_workout_plans_source"),
        CheckConstraint("is_active IN (0, 1)", name="ck_workout_plans_is_active"),
        Index(
            "uq_workout_plans_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    plan_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    name: Mapped[str] = mapped_column(String(200), nullable=False)
    workout_type: Mapped[str] = mapped_column(String(24), nullable=False, default="strength")
    goal: Mapped[str] = mapped_column(String(24), nullable=False, default="general_fitness")
    goal_description: Mapped[str] = mapped_column(Text, nullable=False, default="")
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    is_active: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutPlanItem(Base):
    """Exercise prescription inside a WorkoutPlan."""

    __tablename__ = "workout_plan_items"
    __table_args__ = (
        CheckConstraint(
            "target_sets IS NULL OR target_sets > 0", name="ck_workout_plan_items_target_sets"
        ),
        CheckConstraint(
            "target_reps_min IS NULL OR target_reps_min > 0",
            name="ck_workout_plan_items_reps_min",
        ),
        CheckConstraint(
            "target_reps_max IS NULL OR target_reps_max > 0",
            name="ck_workout_plan_items_reps_max",
        ),
        CheckConstraint(
            "target_weight_kg IS NULL OR target_weight_kg >= 0",
            name="ck_workout_plan_items_weight_kg",
        ),
        CheckConstraint("rest_sec IS NULL OR rest_sec >= 0", name="ck_workout_plan_items_rest_sec"),
        CheckConstraint(
            "target_duration_sec IS NULL OR target_duration_sec > 0",
            name="ck_workout_plan_items_duration_sec",
        ),
        CheckConstraint(
            "target_distance_m IS NULL OR target_distance_m > 0",
            name="ck_workout_plan_items_distance_m",
        ),
        CheckConstraint(
            "target_hr_zone IS NULL OR (target_hr_zone >= 1 AND target_hr_zone <= 5)",
            name="ck_workout_plan_items_hr_zone",
        ),
        Index(
            "uq_workout_plan_items_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    plan_item_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    plan_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("workout_plans.plan_id", ondelete="CASCADE"), nullable=False, index=True
    )
    exercise_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_exercises.exercise_id", ondelete="RESTRICT"),
        nullable=False,
        index=True,
    )
    exercise_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    purpose: Mapped[str] = mapped_column(String(200), nullable=False, default="")
    target_sets: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_reps_min: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_reps_max: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_weight_kg: Mapped[float | None] = mapped_column(Float, nullable=True)
    rest_sec: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_duration_sec: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_distance_m: Mapped[int | None] = mapped_column(Integer, nullable=True)
    target_hr_zone: Mapped[int | None] = mapped_column(Integer, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutSchedule(Base):
    """Weekly split assignment or date override (nullable plan_id = Rest Day)."""

    __tablename__ = "workout_schedule"
    __table_args__ = (
        CheckConstraint(
            "schedule_type IN ('weekly', 'date_override')",
            name="ck_workout_schedule_type",
        ),
        CheckConstraint(
            "day_of_week IS NULL OR (day_of_week >= 0 AND day_of_week <= 6)",
            name="ck_workout_schedule_dow",
        ),
        CheckConstraint("is_active IN (0, 1)", name="ck_workout_schedule_is_active"),
        Index(
            "uq_workout_schedule_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    schedule_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    schedule_type: Mapped[str] = mapped_column(String(24), nullable=False, default="weekly")
    day_of_week: Mapped[int | None] = mapped_column(Integer, nullable=True)
    local_date: Mapped[str | None] = mapped_column(String(10), nullable=True)
    plan_id: Mapped[int | None] = mapped_column(
        Integer, ForeignKey("workout_plans.plan_id", ondelete="SET NULL"), nullable=True, index=True
    )
    slot_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    is_active: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutSession(Base):
    """Completed or in-progress workout session owned by a user profile."""

    __tablename__ = "workout_sessions"
    __table_args__ = (
        CheckConstraint(
            "workout_type IN ('cardio', 'strength', 'mixed')",
            name="ck_workout_sessions_type",
        ),
        CheckConstraint("active_duration_sec >= 0", name="ck_workout_sessions_duration"),
        CheckConstraint(
            "calories_burned IS NULL OR calories_burned >= 0",
            name="ck_workout_sessions_calories",
        ),
        CheckConstraint(
            "calories_source IN ('watch', 'machine', 'manual', 'estimated')",
            name="ck_workout_sessions_calories_source",
        ),
        CheckConstraint(
            "distance_m IS NULL OR distance_m >= 0", name="ck_workout_sessions_distance"
        ),
        CheckConstraint(
            "avg_speed_kmh IS NULL OR avg_speed_kmh >= 0", name="ck_workout_sessions_speed"
        ),
        CheckConstraint(
            "avg_incline_pct IS NULL OR avg_incline_pct >= 0", name="ck_workout_sessions_incline"
        ),
        Index("ix_workout_sessions_user_date", "user_id", "local_date", "start_ts_utc"),
        Index(
            "uq_workout_sessions_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    session_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    plan_id: Mapped[int | None] = mapped_column(
        Integer, ForeignKey("workout_plans.plan_id", ondelete="SET NULL"), nullable=True, index=True
    )
    source_device_mac: Mapped[str | None] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), nullable=True, index=True
    )
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    workout_type: Mapped[str] = mapped_column(String(24), nullable=False, default="strength")
    workout_subtype: Mapped[str] = mapped_column(String(40), nullable=False, default="gym")
    title: Mapped[str] = mapped_column(String(200), nullable=False, default="")
    start_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    end_ts_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    active_duration_sec: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    calories_burned: Mapped[float | None] = mapped_column(Float, nullable=True)
    calories_source: Mapped[str] = mapped_column(String(24), nullable=False, default="estimated")
    distance_m: Mapped[int | None] = mapped_column(Integer, nullable=True)
    avg_speed_kmh: Mapped[float | None] = mapped_column(Float, nullable=True)
    avg_incline_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    avg_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    max_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    min_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutSessionItem(Base):
    """Per-exercise execution record inside a WorkoutSession."""

    __tablename__ = "workout_session_items"
    __table_args__ = (
        CheckConstraint(
            "item_type IN ('strength', 'cardio', 'timed')",
            name="ck_workout_session_items_type",
        ),
        CheckConstraint(
            "status IN ('pending', 'in_progress', 'completed', 'skipped')",
            name="ck_workout_session_items_status",
        ),
        Index(
            "uq_workout_session_items_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    session_item_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    session_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_sessions.session_id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    exercise_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_exercises.exercise_id", ondelete="RESTRICT"),
        nullable=False,
        index=True,
    )
    plan_item_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("workout_plan_items.plan_item_id", ondelete="SET NULL"),
        nullable=True,
        index=True,
    )
    item_type: Mapped[str] = mapped_column(String(24), nullable=False, default="strength")
    status: Mapped[str] = mapped_column(String(24), nullable=False, default="pending")
    planned_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    execution_order: Mapped[int | None] = mapped_column(Integer, nullable=True)
    started_ts_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    completed_ts_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    duration_sec: Mapped[int | None] = mapped_column(Integer, nullable=True)
    distance_m: Mapped[int | None] = mapped_column(Integer, nullable=True)
    calories_burned: Mapped[float | None] = mapped_column(Float, nullable=True)
    avg_speed_kmh: Mapped[float | None] = mapped_column(Float, nullable=True)
    avg_incline_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    avg_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    max_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutSet(Base):
    """Individual strength/timed set inside a WorkoutSessionItem."""

    __tablename__ = "workout_sets"
    __table_args__ = (
        CheckConstraint("set_number >= 1", name="ck_workout_sets_set_number"),
        CheckConstraint(
            "set_type IN ('warmup', 'working', 'drop', 'failure')",
            name="ck_workout_sets_set_type",
        ),
        CheckConstraint("weight_kg >= 0", name="ck_workout_sets_weight_kg"),
        CheckConstraint("reps IS NULL OR reps > 0", name="ck_workout_sets_reps"),
        CheckConstraint(
            "duration_sec IS NULL OR duration_sec > 0", name="ck_workout_sets_duration_sec"
        ),
        CheckConstraint(
            "reps IS NOT NULL OR duration_sec IS NOT NULL",
            name="ck_workout_sets_reps_or_duration",
        ),
        CheckConstraint("rpe IS NULL OR (rpe >= 1.0 AND rpe <= 10.0)", name="ck_workout_sets_rpe"),
        CheckConstraint("rest_sec IS NULL OR rest_sec >= 0", name="ck_workout_sets_rest_sec"),
        Index(
            "uq_workout_sets_user_client_uuid",
            "user_id",
            "client_uuid",
            unique=True,
            sqlite_where=text("client_uuid IS NOT NULL"),
            postgresql_where=text("client_uuid IS NOT NULL"),
        ),
    )

    set_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    session_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_sessions.session_id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    session_item_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_session_items.session_item_id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    exercise_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_exercises.exercise_id", ondelete="RESTRICT"),
        nullable=False,
        index=True,
    )
    set_number: Mapped[int] = mapped_column(Integer, nullable=False)
    set_type: Mapped[str] = mapped_column(String(24), nullable=False, default="working")
    weight_kg: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    reps: Mapped[int | None] = mapped_column(Integer, nullable=True)
    duration_sec: Mapped[int | None] = mapped_column(Integer, nullable=True)
    rpe: Mapped[float | None] = mapped_column(Float, nullable=True)
    rest_sec: Mapped[int | None] = mapped_column(Integer, nullable=True)
    completed_ts_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class WorkoutHrSample(Base):
    """5-second live HR samples recorded during a WorkoutSession."""

    __tablename__ = "workout_hr_samples"
    __table_args__ = (
        CheckConstraint("bpm >= 30 AND bpm <= 240", name="ck_workout_hr_samples_bpm"),
        CheckConstraint(
            "hr_zone IS NULL OR (hr_zone >= 1 AND hr_zone <= 5)",
            name="ck_workout_hr_samples_zone",
        ),
    )

    session_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("workout_sessions.session_id", ondelete="CASCADE"),
        primary_key=True,
    )
    measured_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    bpm: Mapped[int] = mapped_column(Integer, nullable=False)
    hr_zone: Mapped[int | None] = mapped_column(Integer, nullable=True)


class CoachIntervention(Base):
    """User-approved coaching intervention tracked for closed-loop outcome evaluation."""

    __tablename__ = "coach_interventions"
    __table_args__ = (
        CheckConstraint(
            "domain IN ('diet', 'workout', 'sleep', 'lifestyle', 'other')",
            name="ck_coach_interventions_domain",
        ),
        CheckConstraint(
            "status IN ('active', 'evaluated_worked', 'evaluated_neutral', 'evaluated_reverted', 'cancelled')",
            name="ck_coach_interventions_status",
        ),
        CheckConstraint(
            "evaluation_days >= 1 AND evaluation_days <= 365",
            name="ck_coach_interventions_eval_days",
        ),
        Index("ix_coach_interventions_user_status", "user_id", "status", "evaluate_after_date"),
    )

    intervention_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    created_date: Mapped[str] = mapped_column(String(10), nullable=False)
    domain: Mapped[str] = mapped_column(String(32), nullable=False, default="lifestyle")
    title: Mapped[str] = mapped_column(String(200), nullable=False)
    change_summary: Mapped[str] = mapped_column(Text, nullable=False, default="")
    hypothesis: Mapped[str] = mapped_column(Text, nullable=False, default="")
    target_metric: Mapped[str | None] = mapped_column(String(64), nullable=True)
    baseline_value: Mapped[float | None] = mapped_column(Float, nullable=True)
    evaluation_days: Mapped[int] = mapped_column(Integer, nullable=False, default=14)
    evaluate_after_date: Mapped[str] = mapped_column(String(10), nullable=False)
    status: Mapped[str] = mapped_column(String(24), nullable=False, default="active")
    outcome_notes: Mapped[str | None] = mapped_column(Text, nullable=True)
    outcome_value: Mapped[float | None] = mapped_column(Float, nullable=True)
    evaluated_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


class HeartRate1m(Base):
    """1-minute high-resolution heart rate bucket (avg/min/max/count)."""

    __tablename__ = "heart_rate_1m"
    __table_args__ = (
        CheckConstraint("minute_index BETWEEN 0 AND 1439", name="ck_hr1m_minute"),
        CheckConstraint("avg_bpm BETWEEN 30 AND 240", name="ck_hr1m_avg"),
        CheckConstraint("min_bpm BETWEEN 30 AND 240", name="ck_hr1m_min"),
        CheckConstraint("max_bpm BETWEEN 30 AND 240", name="ck_hr1m_max"),
        CheckConstraint("min_bpm <= max_bpm", name="ck_hr1m_min_le_max"),
        CheckConstraint("sample_count >= 1", name="ck_hr1m_count"),
        Index("ix_hr1m_user_date_min", "user_id", "local_date", "minute_index"),
        Index("ix_hr1m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    minute_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    avg_bpm: Mapped[int] = mapped_column(Integer, nullable=False)
    min_bpm: Mapped[int] = mapped_column(Integer, nullable=False)
    max_bpm: Mapped[int] = mapped_column(Integer, nullable=False)
    sample_count: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class HeartRate1sBlock(Base):
    """Lossless packed 1 Hz heart rate 5-minute block (up to 300 bytes/block)."""

    __tablename__ = "heart_rate_1s_blocks"
    __table_args__ = (
        CheckConstraint("slot_index BETWEEN 0 AND 287", name="ck_hr1s_slot"),
        CheckConstraint("sample_count BETWEEN 1 AND 300", name="ck_hr1s_count"),
        Index("ix_hr1s_user_date_slot", "user_id", "local_date", "slot_index"),
        Index("ix_hr1s_user_ts", "user_id", "start_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    slot_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    sample_count: Mapped[int] = mapped_column(Integer, nullable=False)
    bpm_blob: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class Activity1m(Base):
    """1-minute high-resolution activity, intensity, and wear state."""

    __tablename__ = "activity_1m"
    __table_args__ = (
        CheckConstraint("minute_index BETWEEN 0 AND 1439", name="ck_act1m_minute"),
        CheckConstraint("steps >= 0 AND intensity >= 0", name="ck_act1m_nonneg"),
        CheckConstraint(
            "wear_state IN ('worn', 'nonwear', 'charging', 'sleep')",
            name="ck_act1m_wear_state",
        ),
        Index("ix_act1m_user_date_min", "user_id", "local_date", "minute_index"),
        Index("ix_act1m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    minute_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    steps: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    intensity: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    category_raw: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    wear_state: Mapped[str] = mapped_column(String(16), nullable=False, default="worn")
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SpO2Reading(Base):
    """High-resolution SpO2 readings (5-min all-day, overnight OSA, or spot)."""

    __tablename__ = "spo2_readings"
    __table_args__ = (
        CheckConstraint("spo2_pct BETWEEN 70 AND 100", name="ck_spo2_read_pct"),
        CheckConstraint(
            "source IN ('allday_5m', 'osa_overnight', 'spot')",
            name="ck_spo2_read_source",
        ),
        Index("ix_spo2_read_user_date", "user_id", "local_date", "measured_ts_utc"),
        Index("ix_spo2_read_user_ts", "user_id", "measured_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    measured_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    spo2_pct: Mapped[int] = mapped_column(Integer, nullable=False)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="allday_5m")
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class Stress1m(Base):
    """1-minute high-resolution stress readings (1..100)."""

    __tablename__ = "stress_1m"
    __table_args__ = (
        CheckConstraint("minute_index BETWEEN 0 AND 1439", name="ck_stress1m_minute"),
        CheckConstraint("stress_value BETWEEN 1 AND 100", name="ck_stress1m_val"),
        Index("ix_stress1m_user_date_min", "user_id", "local_date", "minute_index"),
        Index("ix_stress1m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    minute_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    stress_value: Mapped[int] = mapped_column(Integer, nullable=False)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SkinTemperature1m(Base):
    """1-minute wrist skin temperature readings (°C)."""

    __tablename__ = "skin_temperature_1m"
    __table_args__ = (
        CheckConstraint("minute_index BETWEEN 0 AND 1439", name="ck_skintemp1m_minute"),
        CheckConstraint("temp_c >= 20.0 AND temp_c <= 45.0", name="ck_skintemp1m_temp"),
        Index("ix_skintemp1m_user_date_min", "user_id", "local_date", "minute_index"),
        Index("ix_skintemp1m_user_ts", "user_id", "bucket_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    minute_index: Mapped[int] = mapped_column(Integer, primary_key=True)
    bucket_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    temp_c: Mapped[float] = mapped_column(Float, nullable=False)
    flags: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class SleepRespiratoryRate(Base):
    """Overnight sleep respiratory rate samples and respiratory events."""

    __tablename__ = "sleep_respiratory_rate"
    __table_args__ = (
        CheckConstraint(
            "breaths_per_min > 0.0 AND breaths_per_min <= 80.0",
            name="ck_resp_rate_bpm",
        ),
        CheckConstraint("is_event IN (0, 1)", name="ck_resp_rate_is_event"),
        Index("ix_resp_rate_user_date", "user_id", "local_date", "measured_ts_utc"),
        Index("ix_resp_rate_user_ts", "user_id", "measured_ts_utc"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    measured_ts_utc: Mapped[int] = mapped_column(Integer, primary_key=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    breaths_per_min: Mapped[float] = mapped_column(Float, nullable=False)
    is_event: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    snr: Mapped[int | None] = mapped_column(Integer, nullable=True)
    first_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class DailyReadinessMetric(Base):
    """Daily aggregated wearable readiness, RHR, PAI, BioCharge, OSA, AFib, and skin temp."""

    __tablename__ = "daily_readiness_metrics"
    __table_args__ = (
        CheckConstraint("afib_event_count >= 0", name="ck_daily_readiness_afib_count"),
        Index("ix_daily_readiness_user_date", "user_id", "local_date"),
    )

    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), primary_key=True
    )
    source_device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="RESTRICT"), primary_key=True
    )
    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    resting_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    max_exercise_hr_bpm: Mapped[int | None] = mapped_column(Integer, nullable=True)
    pai_score: Mapped[float | None] = mapped_column(Float, nullable=True)
    biocharge_score: Mapped[int | None] = mapped_column(Integer, nullable=True)
    overnight_hrv_rmssd: Mapped[float | None] = mapped_column(Float, nullable=True)
    overnight_hrv_sdnn: Mapped[float | None] = mapped_column(Float, nullable=True)
    osa_odi: Mapped[float | None] = mapped_column(Float, nullable=True)
    osa_score: Mapped[int | None] = mapped_column(Integer, nullable=True)
    afib_event_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    avg_skin_temp_c: Mapped[float | None] = mapped_column(Float, nullable=True)
    skin_temp_delta_c: Mapped[float | None] = mapped_column(Float, nullable=True)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    last_sync_run_id: Mapped[int | None] = mapped_column(Integer, nullable=True)


class DeviceAlarm(Base):
    """On-device vibration alarm slots with desired-vs-actual reconciliation state."""

    __tablename__ = "device_alarms"
    __table_args__ = (
        CheckConstraint("alarm_slot >= 0", name="ck_device_alarms_slot"),
        CheckConstraint("hour BETWEEN 0 AND 23", name="ck_device_alarms_hour"),
        CheckConstraint("minute BETWEEN 0 AND 59", name="ck_device_alarms_minute"),
        CheckConstraint("enabled IN (0, 1)", name="ck_device_alarms_enabled"),
        CheckConstraint("snooze IN (0, 1)", name="ck_device_alarms_snooze"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
    )
    alarm_slot: Mapped[int] = mapped_column(Integer, primary_key=True)
    hour: Mapped[int] = mapped_column(Integer, nullable=False)
    minute: Mapped[int] = mapped_column(Integer, nullable=False)
    repeat_mask: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    enabled: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    snooze: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    title: Mapped[str] = mapped_column(String(64), nullable=False, default="")
    desired_state_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    applied_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


EXPORTABLE_TABLES: dict[str, type[Base]] = {
    "users": User,
    "devices": Device,
    "device_assignments": DeviceAssignment,
    "device_configs": DeviceConfig,
    "desired_device_configs": DesiredDeviceConfig,
    "device_alarms": DeviceAlarm,
    "sync_runs": SyncRun,
    "sync_domain_logs": SyncDomainLog,
    "heart_rate_5m": HeartRate5m,
    "heart_rate_1m": HeartRate1m,
    "heart_rate_1s_blocks": HeartRate1sBlock,
    "activity_15m": Activity15m,
    "activity_1m": Activity1m,
    "daily_activity_summary": DailyActivitySummary,
    "spo2_hourly": SpO2Hourly,
    "spo2_readings": SpO2Reading,
    "stress_30m": Stress30m,
    "stress_1m": Stress1m,
    "skin_temperature_1m": SkinTemperature1m,
    "sleep_respiratory_rate": SleepRespiratoryRate,
    "daily_readiness_metrics": DailyReadinessMetric,
    "hrv_30m": HRV30m,
    "sleep_sessions": SleepSession,
    "sleep_segments": SleepSegment,
    "point_measurements": PointMeasurement,
    "battery_readings": BatteryReading,
    "device_alerts": DeviceAlert,
    "energy_scores_5m": EnergyScore5m,
    "daily_notes": DailyNote,
    "body_weight_logs": BodyWeightLog,
    "body_composition_details": BodyCompositionDetail,
    "body_height_logs": BodyHeightLog,
    "body_measurement_sessions": BodyMeasurementSession,
    "body_measurements": BodyMeasurement,
    "body_tape_custom_parts": BodyTapeCustomPart,
    "body_tape_presets": BodyTapePreset,
    "scale_slot_mappings": ScaleSlotMapping,
    "scale_sync_settings": ScaleSyncSetting,
    "food_items": FoodItem,
    "meal_combos": MealCombo,
    "meal_combo_items": MealComboItem,
    "nutrition_goals": NutritionGoal,
    "meal_entries": MealEntry,
    "pending_meal_photos": PendingMealPhoto,
    "water_logs": WaterLog,
    "workout_exercises": WorkoutExercise,
    "workout_plans": WorkoutPlan,
    "workout_plan_items": WorkoutPlanItem,
    "workout_schedule": WorkoutSchedule,
    "workout_sessions": WorkoutSession,
    "workout_session_items": WorkoutSessionItem,
    "workout_sets": WorkoutSet,
    "workout_hr_samples": WorkoutHrSample,
    "coach_interventions": CoachIntervention,
    "mobile_sync_clients": MobileSyncClient,
}

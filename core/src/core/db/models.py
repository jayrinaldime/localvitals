"""SQLAlchemy 2.x ORM table classes (v2 multi-user schema) — portable across SQLite & PostgreSQL."""

from __future__ import annotations

from sqlalchemy import (
    CheckConstraint,
    Float,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship

SCHEMA_VERSION = 2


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
    merge_strategy: Mapped[str] = mapped_column(String(24), nullable=False, default="max")
    birth_year: Mapped[int | None] = mapped_column(Integer, nullable=True)
    sex: Mapped[str | None] = mapped_column(String(16), nullable=True)
    height_cm: Mapped[float | None] = mapped_column(Float, nullable=True)
    avatar_path: Mapped[str | None] = mapped_column(String(256), nullable=True)
    avatar_updated_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    is_default: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


class Device(Base):
    __tablename__ = "devices"
    __table_args__ = (CheckConstraint("is_archived IN (0, 1)", name="ck_devices_is_archived"),)

    device_mac: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str | None] = mapped_column(String(128), nullable=True)
    os_ble_address: Mapped[str | None] = mapped_column(String(64), nullable=True)
    firmware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    hardware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    cap_primary_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    cap_extended_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    capabilities_json: Mapped[str | None] = mapped_column(Text, nullable=True)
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
    )

    log_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False, index=True
    )
    client_uuid: Mapped[str | None] = mapped_column(String(36), nullable=True)
    local_date: Mapped[str] = mapped_column(String(10), nullable=False)
    measured_ts_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    weight_kg: Mapped[float] = mapped_column(Float, nullable=False)
    body_fat_pct: Mapped[float | None] = mapped_column(Float, nullable=True)
    source: Mapped[str] = mapped_column(String(24), nullable=False, default="manual")
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    deleted_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)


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


EXPORTABLE_TABLES: dict[str, type[Base]] = {
    "users": User,
    "devices": Device,
    "device_assignments": DeviceAssignment,
    "device_configs": DeviceConfig,
    "desired_device_configs": DesiredDeviceConfig,
    "sync_runs": SyncRun,
    "sync_domain_logs": SyncDomainLog,
    "heart_rate_5m": HeartRate5m,
    "activity_15m": Activity15m,
    "daily_activity_summary": DailyActivitySummary,
    "spo2_hourly": SpO2Hourly,
    "stress_30m": Stress30m,
    "hrv_30m": HRV30m,
    "sleep_sessions": SleepSession,
    "sleep_segments": SleepSegment,
    "point_measurements": PointMeasurement,
    "battery_readings": BatteryReading,
    "device_alerts": DeviceAlert,
    "energy_scores_5m": EnergyScore5m,
    "daily_notes": DailyNote,
    "body_weight_logs": BodyWeightLog,
    "body_height_logs": BodyHeightLog,
    "mobile_sync_clients": MobileSyncClient,
}

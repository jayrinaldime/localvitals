"""SQLAlchemy 2.x ORM table classes — portable across SQLite, PostgreSQL, and other RDBMS."""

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
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship


class Base(DeclarativeBase):
    """Base class for all shared watch ORM models."""


class Device(Base):
    __tablename__ = "devices"

    device_mac: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str | None] = mapped_column(String(128), nullable=True)
    os_ble_address: Mapped[str | None] = mapped_column(String(64), nullable=True)
    firmware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    hardware_rev: Mapped[str | None] = mapped_column(String(128), nullable=True)
    cap_primary_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    cap_extended_hex: Mapped[str | None] = mapped_column(String(64), nullable=True)
    capabilities_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    first_seen_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    last_seen_utc: Mapped[int] = mapped_column(Integer, nullable=False)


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
    started_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    finished_utc: Mapped[int | None] = mapped_column(Integer, nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    tz_offset_min: Mapped[int] = mapped_column(Integer, nullable=False)
    lookback_days: Mapped[int] = mapped_column(Integer, nullable=False)
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)

    domain_logs: Mapped[list["SyncDomainLog"]] = relationship(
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

    sync_run: Mapped["SyncRun"] = relationship(back_populates="domain_logs")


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
        Index("ix_hr5m_device_ts", "device_mac", "bucket_ts_utc"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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
        Index("ix_act15m_device_ts", "device_mac", "bucket_ts_utc"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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
        Index("ix_spo2_device_ts", "device_mac", "bucket_ts_utc"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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
        Index("ix_stress_device_ts", "device_mac", "bucket_ts_utc"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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
        Index("ix_hrv_device_ts", "device_mac", "bucket_ts_utc"),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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
        UniqueConstraint("device_mac", "is_nap", "start_ts_utc", name="uq_sleep_session_natural"),
        CheckConstraint("is_nap IN (0, 1)", name="ck_sleep_is_nap"),
        Index("ix_sleep_device_date", "device_mac", "local_date"),
    )

    session_id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), nullable=False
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

    segments: Mapped[list["SleepSegment"]] = relationship(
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

    session: Mapped["SleepSession"] = relationship(back_populates="segments")


class PointMeasurement(Base):
    __tablename__ = "point_measurements"
    __table_args__ = (
        CheckConstraint(
            "metric_type IN ('hr', 'spo2', 'stress', 'hrv')", name="ck_point_metric_type"
        ),
        CheckConstraint(
            "source IN ('manual_history', 'live_ble', 'push_alert')", name="ck_point_source"
        ),
    )

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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

    device_mac: Mapped[str] = mapped_column(
        String(32), ForeignKey("devices.device_mac", ondelete="CASCADE"), primary_key=True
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

    local_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    actual_sleep_start: Mapped[str | None] = mapped_column(String(5), nullable=True)
    actual_sleep_end: Mapped[str | None] = mapped_column(String(5), nullable=True)
    actual_sleep_quality: Mapped[int | None] = mapped_column(Integer, nullable=True)
    nap_windows_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    tags_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    notes: Mapped[str] = mapped_column(Text, nullable=False, default="")
    created_utc: Mapped[int] = mapped_column(Integer, nullable=False)
    updated_utc: Mapped[int] = mapped_column(Integer, nullable=False)


EXPORTABLE_TABLES: dict[str, type[Base]] = {
    "devices": Device,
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
}

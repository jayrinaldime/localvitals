"""Database integrity, deduplication, and sync-audit verifier (v2 multi-user schema)."""

from __future__ import annotations

from dataclasses import dataclass

from sqlalchemy import func, select, text

from core.db.models import (
    Activity15m,
    BatteryReading,
    DailyActivitySummary,
    DailyNote,
    Device,
    DeviceAlert,
    DeviceAssignment,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    PointMeasurement,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncDomainLog,
    SyncRun,
    User,
)
from core.db.repository import WatchRepository


@dataclass(slots=True)
class TableCoverage:
    table: str
    rows: int
    min_date: str | None = None
    max_date: str | None = None


@dataclass(slots=True)
class VerificationReport:
    dialect: str
    integrity_ok: bool
    integrity_messages: list[str]
    foreign_key_violations: int
    duplicate_violations: dict[str, int]
    accounting_mismatches: int
    recent_sync_runs: list[dict[str, object]]
    coverage: list[TableCoverage]

    @property
    def passed(self) -> bool:
        return (
            self.integrity_ok
            and self.foreign_key_violations == 0
            and all(v == 0 for v in self.duplicate_violations.values())
            and self.accounting_mismatches == 0
        )


def verify_database(repo: WatchRepository) -> VerificationReport:
    dialect = repo.engine.dialect.name
    integrity_ok = True
    integrity_messages: list[str] = []
    fk_violations = 0

    if dialect == "sqlite":
        with repo.engine.connect() as conn:
            rows = conn.execute(text("PRAGMA integrity_check;")).fetchall()
            integrity_messages = [str(r[0]) for r in rows]
            integrity_ok = integrity_messages == ["ok"]
            fk_rows = conn.execute(text("PRAGMA foreign_key_check;")).fetchall()
            fk_violations = len(fk_rows)

    dup_checks: dict[str, int] = {}
    with repo.session() as sess:
        # Check natural unique keys explicitly (defense-in-depth beyond PK/UQ constraints)
        key_specs = [
            (
                "heart_rate_5m",
                HeartRate5m,
                (
                    HeartRate5m.user_id,
                    HeartRate5m.source_device_mac,
                    HeartRate5m.local_date,
                    HeartRate5m.slot_index,
                ),
            ),
            (
                "activity_15m",
                Activity15m,
                (
                    Activity15m.user_id,
                    Activity15m.source_device_mac,
                    Activity15m.local_date,
                    Activity15m.slot_index,
                ),
            ),
            (
                "daily_activity_summary",
                DailyActivitySummary,
                (
                    DailyActivitySummary.user_id,
                    DailyActivitySummary.source_device_mac,
                    DailyActivitySummary.local_date,
                ),
            ),
            (
                "spo2_hourly",
                SpO2Hourly,
                (
                    SpO2Hourly.user_id,
                    SpO2Hourly.source_device_mac,
                    SpO2Hourly.local_date,
                    SpO2Hourly.hour_index,
                ),
            ),
            (
                "stress_30m",
                Stress30m,
                (
                    Stress30m.user_id,
                    Stress30m.source_device_mac,
                    Stress30m.local_date,
                    Stress30m.slot_index,
                ),
            ),
            (
                "hrv_30m",
                HRV30m,
                (
                    HRV30m.user_id,
                    HRV30m.source_device_mac,
                    HRV30m.local_date,
                    HRV30m.slot_index,
                ),
            ),
            (
                "sleep_sessions",
                SleepSession,
                (
                    SleepSession.user_id,
                    SleepSession.source_device_mac,
                    SleepSession.is_nap,
                    SleepSession.start_ts_utc,
                ),
            ),
            (
                "point_measurements",
                PointMeasurement,
                (
                    PointMeasurement.user_id,
                    PointMeasurement.source_device_mac,
                    PointMeasurement.metric_type,
                    PointMeasurement.measured_ts_utc,
                    PointMeasurement.source,
                ),
            ),
            (
                "energy_scores_5m",
                EnergyScore5m,
                (EnergyScore5m.user_id, EnergyScore5m.local_date, EnergyScore5m.slot_index),
            ),
            (
                "daily_notes",
                DailyNote,
                (DailyNote.user_id, DailyNote.local_date),
            ),
        ]
        for name, model, cols in key_specs:
            subq = (
                select(func.count().label("cnt"))
                .select_from(model)
                .group_by(*cols)
                .having(func.count() > 1)
                .subquery()
            )
            dup_checks[name] = int(sess.scalar(select(func.count()).select_from(subq)) or 0)

        # Verify sync_domain_logs accounting invariant: inserted + updated + unchanged == valid_records
        mismatch_count = int(
            sess.scalar(
                select(func.count())
                .select_from(SyncDomainLog)
                .where(
                    (SyncDomainLog.inserted + SyncDomainLog.updated + SyncDomainLog.unchanged)
                    != SyncDomainLog.valid_records
                )
            )
            or 0
        )

        runs = sess.scalars(select(SyncRun).order_by(SyncRun.run_id.desc()).limit(10)).all()
        recent_runs: list[dict[str, object]] = [
            {
                "run_id": r.run_id,
                "device_mac": r.device_mac,
                "user_id": r.user_id,
                "started_utc": r.started_utc,
                "finished_utc": r.finished_utc,
                "status": r.status,
                "lookback_days": r.lookback_days,
                "error_message": r.error_message,
            }
            for r in runs
        ]

        coverage: list[TableCoverage] = []
        date_tables = [
            ("users", User, None),
            ("devices", Device, None),
            ("device_assignments", DeviceAssignment, None),
            ("sync_runs", SyncRun, None),
            ("battery_readings", BatteryReading, None),
            ("device_alerts", DeviceAlert, None),
            ("heart_rate_5m", HeartRate5m, HeartRate5m.local_date),
            ("activity_15m", Activity15m, Activity15m.local_date),
            ("daily_activity_summary", DailyActivitySummary, DailyActivitySummary.local_date),
            ("spo2_hourly", SpO2Hourly, SpO2Hourly.local_date),
            ("stress_30m", Stress30m, Stress30m.local_date),
            ("hrv_30m", HRV30m, HRV30m.local_date),
            ("sleep_sessions", SleepSession, SleepSession.local_date),
            ("sleep_segments", SleepSegment, None),
            ("point_measurements", PointMeasurement, None),
            ("energy_scores_5m", EnergyScore5m, EnergyScore5m.local_date),
            ("daily_notes", DailyNote, DailyNote.local_date),
        ]
        for label, model, date_col in date_tables:
            row_count = int(sess.scalar(select(func.count()).select_from(model)) or 0)
            min_d = max_d = None
            if date_col is not None and row_count > 0:
                min_d = sess.scalar(select(func.min(date_col)))
                max_d = sess.scalar(select(func.max(date_col)))
            coverage.append(
                TableCoverage(table=label, rows=row_count, min_date=min_d, max_date=max_d)
            )

    return VerificationReport(
        dialect=dialect,
        integrity_ok=integrity_ok,
        integrity_messages=integrity_messages,
        foreign_key_violations=fk_violations,
        duplicate_violations=dup_checks,
        accounting_mismatches=mismatch_count,
        recent_sync_runs=recent_runs,
        coverage=coverage,
    )

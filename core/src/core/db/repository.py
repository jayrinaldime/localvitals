"""Database-portable SQLAlchemy repository with strict deduplication and write accounting."""

from __future__ import annotations

import datetime
import json
import time
from pathlib import Path
from typing import Iterable

import pandas as pd
from sqlalchemy import Engine, delete, func, select
from sqlalchemy.orm import Session

from core.db.connection import build_engine, build_session_factory
from core.db.models import (
    EXPORTABLE_TABLES,
    Activity15m,
    BatteryReading,
    DailyActivitySummary,
    DesiredDeviceConfig,
    Device,
    DeviceAlert,
    DeviceConfig,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    PointMeasurement,
    RawSyncPayload,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncDomainLog,
    SyncRun,
)
from core.schemas import (
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    DeviceAlertDTO,
    DeviceInfoDTO,
    EnergyScore5mDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    PointMeasurementDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
    Stress30mDTO,
    WriteStats,
)


class WatchRepository:
    """Transactional ORM repository guaranteeing zero duplicates across all backends."""

    def __init__(self, engine: Engine) -> None:
        self.engine = engine
        self._session_factory = build_session_factory(engine)

    @classmethod
    def from_config(
        cls,
        db_path: Path | str | None = None,
        db_url: str | None = None,
    ) -> "WatchRepository":
        return cls(build_engine(db_path=db_path, db_url=db_url))

    def session(self) -> Session:
        return self._session_factory()

    # ------------------------------------------------------------------
    # Device & Configs
    # ------------------------------------------------------------------

    def upsert_device(self, info: DeviceInfoDTO, now_utc: int | None = None) -> Device:
        ts = now_utc if now_utc is not None else int(time.time())
        caps_blob: dict[str, object] = {}
        if info.primary_caps is not None:
            caps_blob["primary"] = info.primary_caps.model_dump()
        if info.extended_caps is not None:
            caps_blob["extended"] = info.extended_caps.model_dump()
        caps_json = json.dumps(caps_blob, sort_keys=True) if caps_blob else None

        with self.session() as sess:
            with sess.begin():
                dev = sess.get(Device, info.device_mac)
                if dev is None:
                    dev = Device(
                        device_mac=info.device_mac,
                        name=info.name,
                        os_ble_address=info.os_ble_address,
                        firmware_rev=info.firmware_rev,
                        hardware_rev=info.hardware_rev,
                        cap_primary_hex=info.cap_primary_hex,
                        cap_extended_hex=info.cap_extended_hex,
                        capabilities_json=caps_json,
                        first_seen_utc=ts,
                        last_seen_utc=ts,
                    )
                    sess.add(dev)
                else:
                    if info.name:
                        dev.name = info.name
                    if info.os_ble_address:
                        dev.os_ble_address = info.os_ble_address
                    if info.firmware_rev:
                        dev.firmware_rev = info.firmware_rev
                    if info.hardware_rev:
                        dev.hardware_rev = info.hardware_rev
                    if info.cap_primary_hex:
                        dev.cap_primary_hex = info.cap_primary_hex
                    if info.cap_extended_hex:
                        dev.cap_extended_hex = info.cap_extended_hex
                    if caps_json:
                        dev.capabilities_json = caps_json
                    dev.last_seen_utc = ts
                return dev

    def get_device(self, device_mac: str) -> Device | None:
        with self.session() as sess:
            return sess.get(Device, device_mac)

    def get_latest_local_date(self, domain: str, device_mac: str) -> datetime.date | None:
        """Return the most recent local_date stored for a time-series domain, or None if empty."""
        domain_models = {
            "activity_15m": Activity15m,
            "hr_5m": HeartRate5m,
            "stress_30m": Stress30m,
            "hrv_30m": HRV30m,
            "spo2_hourly": SpO2Hourly,
            "sleep": SleepSession,
            "daily_summary": DailyActivitySummary,
        }
        model = domain_models.get(domain)
        if model is None:
            return None
        with self.session() as sess:
            max_date = sess.scalar(
                select(func.max(model.local_date)).where(model.device_mac == device_mac)
            )
            return datetime.date.fromisoformat(max_date) if max_date else None

    def get_incomplete_energy_dates(self, device_mac: str, before_date: str) -> list[str]:
        """Return past local_dates (< before_date) that have telemetry but fewer than 288 energy slots."""
        telemetry_models = (
            HeartRate5m,
            Activity15m,
            SleepSession,
            Stress30m,
            HRV30m,
            SpO2Hourly,
        )
        candidate_dates: set[str] = set()
        with self.session() as sess:
            for model in telemetry_models:
                rows = sess.scalars(
                    select(model.local_date)
                    .where(model.device_mac == device_mac, model.local_date < before_date)
                    .distinct()
                ).all()
                candidate_dates.update(rows)

            if not candidate_dates:
                return []

            counts = dict(
                sess.execute(
                    select(EnergyScore5m.local_date, func.count(EnergyScore5m.slot_index))
                    .where(
                        EnergyScore5m.device_mac == device_mac,
                        EnergyScore5m.local_date < before_date,
                    )
                    .group_by(EnergyScore5m.local_date)
                ).all()
            )

        return sorted(d for d in candidate_dates if int(counts.get(d, 0)) < 288)

    def upsert_device_config(
        self,
        device_mac: str,
        config_key: str,
        config_dict: dict[str, object],
        raw_hex: str = "",
        now_utc: int | None = None,
    ) -> None:
        ts = now_utc if now_utc is not None else int(time.time())
        payload_json = json.dumps(config_dict, sort_keys=True)
        with self.session() as sess:
            with sess.begin():
                row = sess.get(DeviceConfig, (device_mac, config_key))
                if row is None:
                    sess.add(
                        DeviceConfig(
                            device_mac=device_mac,
                            config_key=config_key,
                            config_json=payload_json,
                            raw_hex=raw_hex,
                            updated_utc=ts,
                        )
                    )
                else:
                    row.config_json = payload_json
                    row.raw_hex = raw_hex
                    row.updated_utc = ts

    def get_device_configs(self, device_mac: str) -> dict[str, DeviceConfig]:
        with self.session() as sess:
            rows = (
                sess.execute(select(DeviceConfig).where(DeviceConfig.device_mac == device_mac))
                .scalars()
                .all()
            )
            return {r.config_key: r for r in rows}

    def get_desired_device_configs(self, device_mac: str) -> dict[str, DesiredDeviceConfig]:
        with self.session() as sess:
            rows = (
                sess.execute(
                    select(DesiredDeviceConfig).where(DesiredDeviceConfig.device_mac == device_mac)
                )
                .scalars()
                .all()
            )
            return {r.config_key: r for r in rows}

    def upsert_desired_device_config(
        self,
        device_mac: str,
        config_key: str,
        config_dict: dict[str, object],
        now_utc: int | None = None,
    ) -> DesiredDeviceConfig:
        ts = now_utc if now_utc is not None else int(time.time())
        payload_json = json.dumps(config_dict, sort_keys=True)
        with self.session() as sess:
            with sess.begin():
                row = sess.get(DesiredDeviceConfig, (device_mac, config_key))
                if row is None:
                    row = DesiredDeviceConfig(
                        device_mac=device_mac,
                        config_key=config_key,
                        config_json=payload_json,
                        updated_utc=ts,
                        applied_utc=None,
                    )
                    sess.add(row)
                else:
                    row.config_json = payload_json
                    row.updated_utc = ts
                return row

    def mark_desired_config_applied(
        self,
        device_mac: str,
        config_key: str,
        applied_utc: int | None = None,
    ) -> None:
        ts = applied_utc if applied_utc is not None else int(time.time())
        with self.session() as sess:
            with sess.begin():
                row = sess.get(DesiredDeviceConfig, (device_mac, config_key))
                if row is not None:
                    row.applied_utc = ts

    # ------------------------------------------------------------------
    # Sync Audit Runs & Raw Payloads
    # ------------------------------------------------------------------

    def start_sync_run(
        self,
        device_mac: str,
        tz_offset_min: int,
        lookback_days: int,
        started_utc: int | None = None,
    ) -> int:
        ts = started_utc if started_utc is not None else int(time.time())
        with self.session() as sess:
            with sess.begin():
                run = SyncRun(
                    device_mac=device_mac,
                    started_utc=ts,
                    status="running",
                    tz_offset_min=tz_offset_min,
                    lookback_days=lookback_days,
                )
                sess.add(run)
                sess.flush()
                return run.run_id

    def finish_sync_run(
        self,
        run_id: int,
        status: str,
        error_message: str | None = None,
        finished_utc: int | None = None,
    ) -> None:
        ts = finished_utc if finished_utc is not None else int(time.time())
        with self.session() as sess:
            with sess.begin():
                run = sess.get(SyncRun, run_id)
                if run is not None:
                    run.status = status
                    run.finished_utc = ts
                    run.error_message = error_message

    def record_domain_log(
        self,
        run_id: int,
        stats: WriteStats,
        status: str = "completed",
        error_message: str | None = None,
    ) -> None:
        with self.session() as sess:
            with sess.begin():
                self._write_domain_log_in_session(sess, run_id, stats, status, error_message)

    @staticmethod
    def _write_domain_log_in_session(
        sess: Session,
        run_id: int,
        stats: WriteStats,
        status: str = "completed",
        error_message: str | None = None,
    ) -> None:
        existing = sess.get(SyncDomainLog, (run_id, stats.domain))
        if existing is None:
            sess.add(
                SyncDomainLog(
                    run_id=run_id,
                    domain=stats.domain,
                    fetched_raw=stats.fetched_raw,
                    valid_records=stats.valid_records,
                    skipped_invalid=stats.skipped_invalid,
                    inserted=stats.inserted,
                    updated=stats.updated,
                    unchanged=stats.unchanged,
                    payload_sha256=stats.payload_sha256,
                    status=status,
                    error_message=error_message,
                )
            )
        else:
            existing.fetched_raw = stats.fetched_raw
            existing.valid_records = stats.valid_records
            existing.skipped_invalid = stats.skipped_invalid
            existing.inserted = stats.inserted
            existing.updated = stats.updated
            existing.unchanged = stats.unchanged
            existing.payload_sha256 = stats.payload_sha256
            existing.status = status
            existing.error_message = error_message

    def save_raw_payload(
        self,
        run_id: int,
        domain: str,
        cmd_hex: str,
        raw_hex: str,
        sha256: str,
        day_offset: int | None = None,
    ) -> None:
        with self.session() as sess:
            with sess.begin():
                sess.add(
                    RawSyncPayload(
                        run_id=run_id,
                        domain=domain,
                        day_offset=day_offset,
                        cmd_hex=cmd_hex,
                        raw_hex=raw_hex,
                        sha256=sha256,
                    )
                )

    # ------------------------------------------------------------------
    # Idempotent Domain Upserts (Atomic + Deduplicated)
    # ------------------------------------------------------------------

    def upsert_battery_readings(
        self,
        records: Iterable[BatteryReadingDTO],
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.recorded_ts_utc): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(BatteryReading, key)
                    if row is None:
                        sess.add(
                            BatteryReading(
                                device_mac=r.device_mac,
                                recorded_ts_utc=r.recorded_ts_utc,
                                level_pct=r.level_pct,
                                is_charging=1 if r.is_charging else 0,
                                source=r.source,
                            )
                        )
                        inserted += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="battery",
                    fetched_raw=len(deduped),
                    valid_records=len(deduped),
                    skipped_invalid=0,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_alert(self, alert: DeviceAlertDTO) -> bool:
        with self.session() as sess:
            with sess.begin():
                key = (alert.device_mac, alert.alert_type, alert.triggered_ts_utc)
                if sess.get(DeviceAlert, key) is not None:
                    return False
                sess.add(
                    DeviceAlert(
                        device_mac=alert.device_mac,
                        alert_type=alert.alert_type,
                        triggered_ts_utc=alert.triggered_ts_utc,
                        value=alert.value,
                        message=alert.message,
                    )
                )
                return True

    def upsert_heart_rate_5m(
        self,
        records: Iterable[HeartRate5mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        # Collapse any intra-batch duplicate slots before DB write
        deduped = {(r.device_mac, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(HeartRate5m, key)
                    if row is None:
                        sess.add(
                            HeartRate5m(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                slot_index=r.slot_index,
                                bucket_ts_utc=r.bucket_ts_utc,
                                tz_offset_min=r.tz_offset_min,
                                bpm=r.bpm,
                                first_sync_run_id=run_id,
                                last_sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    elif row.bpm != r.bpm:
                        row.bpm = r.bpm
                        row.bucket_ts_utc = r.bucket_ts_utc
                        row.tz_offset_min = r.tz_offset_min
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="hr_5m",
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_activity_15m(
        self,
        records: Iterable[Activity15mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(Activity15m, key)
                    if row is None:
                        sess.add(
                            Activity15m(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                slot_index=r.slot_index,
                                bucket_ts_utc=r.bucket_ts_utc,
                                tz_offset_min=r.tz_offset_min,
                                steps=r.steps,
                                calories=r.calories,
                                distance_m=r.distance_m,
                                first_sync_run_id=run_id,
                                last_sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    elif (
                        row.steps != r.steps
                        or row.calories != r.calories
                        or row.distance_m != r.distance_m
                    ):
                        row.steps = r.steps
                        row.calories = r.calories
                        row.distance_m = r.distance_m
                        row.bucket_ts_utc = r.bucket_ts_utc
                        row.tz_offset_min = r.tz_offset_min
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="activity_15m",
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_daily_summary(
        self,
        record: DailyActivitySummaryDTO,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                row = sess.get(DailyActivitySummary, (record.device_mac, record.local_date))
                if row is None:
                    sess.add(
                        DailyActivitySummary(
                            device_mac=record.device_mac,
                            local_date=record.local_date,
                            total_steps=record.total_steps,
                            running_steps=record.running_steps,
                            calories=record.calories,
                            distance_m=record.distance_m,
                            active_seconds=record.active_seconds,
                            updated_utc=record.updated_utc,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted = 1
                elif (
                    row.total_steps != record.total_steps
                    or row.running_steps != record.running_steps
                    or row.calories != record.calories
                    or row.distance_m != record.distance_m
                    or row.active_seconds != record.active_seconds
                ):
                    row.total_steps = record.total_steps
                    row.running_steps = record.running_steps
                    row.calories = record.calories
                    row.distance_m = record.distance_m
                    row.active_seconds = record.active_seconds
                    row.updated_utc = record.updated_utc
                    row.last_sync_run_id = run_id
                    updated = 1
                else:
                    unchanged = 1
                stats = WriteStats(
                    domain="daily_summary",
                    fetched_raw=1,
                    valid_records=1,
                    skipped_invalid=0,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_spo2_hourly(
        self,
        records: Iterable[SpO2HourlyDTO],
        fetched_raw: int,
        skipped_invalid: int,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.local_date, r.hour_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(SpO2Hourly, key)
                    if row is None:
                        sess.add(
                            SpO2Hourly(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                hour_index=r.hour_index,
                                bucket_ts_utc=r.bucket_ts_utc,
                                tz_offset_min=r.tz_offset_min,
                                min_spo2=r.min_spo2,
                                max_spo2=r.max_spo2,
                                first_sync_run_id=run_id,
                                last_sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    elif row.min_spo2 != r.min_spo2 or row.max_spo2 != r.max_spo2:
                        row.min_spo2 = r.min_spo2
                        row.max_spo2 = r.max_spo2
                        row.bucket_ts_utc = r.bucket_ts_utc
                        row.tz_offset_min = r.tz_offset_min
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="spo2_hourly",
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_stress_30m(
        self,
        records: Iterable[Stress30mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(Stress30m, key)
                    if row is None:
                        sess.add(
                            Stress30m(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                slot_index=r.slot_index,
                                bucket_ts_utc=r.bucket_ts_utc,
                                tz_offset_min=r.tz_offset_min,
                                stress_value=r.stress_value,
                                first_sync_run_id=run_id,
                                last_sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    elif row.stress_value != r.stress_value:
                        row.stress_value = r.stress_value
                        row.bucket_ts_utc = r.bucket_ts_utc
                        row.tz_offset_min = r.tz_offset_min
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="stress_30m",
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_hrv_30m(
        self,
        records: Iterable[HRV30mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(HRV30m, key)
                    if row is None:
                        sess.add(
                            HRV30m(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                slot_index=r.slot_index,
                                bucket_ts_utc=r.bucket_ts_utc,
                                tz_offset_min=r.tz_offset_min,
                                hrv_ms=r.hrv_ms,
                                first_sync_run_id=run_id,
                                last_sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    elif row.hrv_ms != r.hrv_ms:
                        row.hrv_ms = r.hrv_ms
                        row.bucket_ts_utc = r.bucket_ts_utc
                        row.tz_offset_min = r.tz_offset_min
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain="hrv_30m",
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_sleep_sessions(
        self,
        sessions_in: Iterable[SleepSessionDTO],
        fetched_raw: int,
        skipped_invalid: int,
        domain: str = "sleep",
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(s.device_mac, 1 if s.is_nap else 0, s.start_ts_utc): s for s in sessions_in}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for (mac, is_nap_int, start_ts), s in deduped.items():
                    existing = sess.scalar(
                        select(SleepSession).where(
                            SleepSession.device_mac == mac,
                            SleepSession.is_nap == is_nap_int,
                            SleepSession.start_ts_utc == start_ts,
                        )
                    )
                    if existing is None:
                        new_sess = SleepSession(
                            device_mac=mac,
                            local_date=s.local_date,
                            is_nap=is_nap_int,
                            start_ts_utc=s.start_ts_utc,
                            end_ts_utc=s.end_ts_utc,
                            tz_offset_min=s.tz_offset_min,
                            total_min=s.total_min,
                            deep_min=s.deep_min,
                            light_min=s.light_min,
                            rem_min=s.rem_min,
                            awake_min=s.awake_min,
                            protocol_version=s.protocol_version,
                            segments_sha256=s.segments_sha256,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                        new_sess.segments = [
                            SleepSegment(
                                seq_index=seg.seq_index,
                                stage=seg.stage,
                                raw_stage_code=seg.raw_stage_code,
                                start_ts_utc=seg.start_ts_utc,
                                duration_min=seg.duration_min,
                            )
                            for seg in s.segments
                        ]
                        sess.add(new_sess)
                        inserted += 1
                    elif (
                        existing.segments_sha256 != s.segments_sha256
                        or existing.end_ts_utc != s.end_ts_utc
                    ):
                        existing.local_date = s.local_date
                        existing.end_ts_utc = s.end_ts_utc
                        existing.tz_offset_min = s.tz_offset_min
                        existing.total_min = s.total_min
                        existing.deep_min = s.deep_min
                        existing.light_min = s.light_min
                        existing.rem_min = s.rem_min
                        existing.awake_min = s.awake_min
                        existing.protocol_version = s.protocol_version
                        existing.segments_sha256 = s.segments_sha256
                        existing.last_sync_run_id = run_id
                        existing.segments.clear()
                        sess.flush()
                        existing.segments.extend(
                            SleepSegment(
                                seq_index=seg.seq_index,
                                stage=seg.stage,
                                raw_stage_code=seg.raw_stage_code,
                                start_ts_utc=seg.start_ts_utc,
                                duration_min=seg.duration_min,
                            )
                            for seg in s.segments
                        )
                        updated += 1
                    else:
                        unchanged += 1

                stats = WriteStats(
                    domain=domain,
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=updated,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_point_measurements(
        self,
        records: Iterable[PointMeasurementDTO],
        fetched_raw: int,
        skipped_invalid: int,
        domain: str = "point_measurements",
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(r.device_mac, r.metric_type, r.measured_ts_utc, r.source): r for r in records}
        inserted = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    if sess.get(PointMeasurement, key) is None:
                        sess.add(
                            PointMeasurement(
                                device_mac=r.device_mac,
                                metric_type=r.metric_type,
                                measured_ts_utc=r.measured_ts_utc,
                                source=r.source,
                                tz_offset_min=r.tz_offset_min,
                                value=r.value,
                                sync_run_id=run_id,
                            )
                        )
                        inserted += 1
                    else:
                        unchanged += 1
                stats = WriteStats(
                    domain=domain,
                    fetched_raw=fetched_raw,
                    valid_records=len(deduped),
                    skipped_invalid=skipped_invalid,
                    inserted=inserted,
                    updated=0,
                    unchanged=unchanged,
                    payload_sha256=payload_sha256,
                )
                if run_id is not None:
                    self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_energy_scores(self, records: Iterable[EnergyScore5mDTO]) -> WriteStats:
        deduped = {(r.device_mac, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess:
            with sess.begin():
                for key, r in deduped.items():
                    row = sess.get(EnergyScore5m, key)
                    if row is None:
                        sess.add(
                            EnergyScore5m(
                                device_mac=r.device_mac,
                                local_date=r.local_date,
                                slot_index=r.slot_index,
                                score=r.score,
                                delta=r.delta,
                                driver=r.driver,
                                computed_utc=r.computed_utc,
                            )
                        )
                        inserted += 1
                    elif (
                        row.score != r.score
                        or abs(row.delta - r.delta) > 1e-6
                        or row.driver != r.driver
                    ):
                        row.score = r.score
                        row.delta = r.delta
                        row.driver = r.driver
                        row.computed_utc = r.computed_utc
                        updated += 1
                    else:
                        unchanged += 1
        return WriteStats(
            domain="energy_scores_5m",
            fetched_raw=len(deduped),
            valid_records=len(deduped),
            skipped_invalid=0,
            inserted=inserted,
            updated=updated,
            unchanged=unchanged,
        )

    def prune_energy_scores_after(self, device_mac: str, local_date: str, max_slot: int) -> int:
        """Delete stale projected energy_scores_5m rows beyond max_slot for a given day."""
        with self.session() as sess:
            with sess.begin():
                result = sess.execute(
                    delete(EnergyScore5m).where(
                        EnergyScore5m.device_mac == device_mac,
                        EnergyScore5m.local_date == local_date,
                        EnergyScore5m.slot_index > max_slot,
                    )
                )
                return int(result.rowcount or 0)

    # ------------------------------------------------------------------
    # Pandas Query & Export Helpers
    # ------------------------------------------------------------------

    def read_table_df(
        self,
        table_name: str,
        device_mac: str | None = None,
        date_from: str | None = None,
        date_to: str | None = None,
    ) -> pd.DataFrame:
        if table_name not in EXPORTABLE_TABLES:
            raise ValueError(f"Unknown table '{table_name}'. Valid: {sorted(EXPORTABLE_TABLES)}")
        model = EXPORTABLE_TABLES[table_name]
        stmt = select(model)
        if device_mac and hasattr(model, "device_mac"):
            stmt = stmt.where(model.device_mac == device_mac)
        if date_from and hasattr(model, "local_date"):
            stmt = stmt.where(model.local_date >= date_from)
        if date_to and hasattr(model, "local_date"):
            stmt = stmt.where(model.local_date <= date_to)
        with self.engine.connect() as conn:
            return pd.read_sql_query(stmt, conn)

"""Pure offline evaluator that derives all Home Assistant MQTT states from SQLAlchemy."""

from __future__ import annotations

import datetime
from typing import Any, Protocol

from pydantic import BaseModel, Field
from sqlalchemy import desc, select
from sqlalchemy.orm import Session

from core.db.models import (
    Activity15m,
    BatteryReading,
    DailyActivitySummary,
    HeartRate5m,
    PointMeasurement,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncRun,
)


class StateThresholds(Protocol):
    """Threshold configuration required to derive watch states offline."""

    low_battery_pct: int
    worn_max_age_min: int
    sleep_recent_window_min: int
    activity_recent_window_min: int
    activity_step_threshold: int


class DefaultStateThresholds(BaseModel):
    """Default thresholds for offline watch state evaluation."""

    low_battery_pct: int = 10
    worn_max_age_min: int = 40
    sleep_recent_window_min: int = 45
    activity_recent_window_min: int = 45
    activity_step_threshold: int = 20


def _utc_iso(ts_utc: int | None) -> str | None:
    if ts_utc is None:
        return None
    return datetime.datetime.fromtimestamp(ts_utc, tz=datetime.UTC).isoformat()


def _stress_zone(value: int | None) -> str | None:
    if value is None:
        return None
    if value < 30:
        return "relaxed"
    if value < 60:
        return "normal"
    if value < 80:
        return "medium"
    return "high"


class WatchStateSnapshot(BaseModel):
    """Complete snapshot of watch telemetry and derived states for MQTT publishing."""

    evaluated_at_utc: int

    # Battery & Charging
    battery_pct: int | None = None
    battery_ts_utc: int | None = None
    is_charging: bool | None = None
    low_battery: bool = False
    full_charge: bool = False

    # Wear detection (derived offline from HR + charging)
    worn: bool | None = None
    worn_attributes: dict[str, Any] = Field(default_factory=dict)

    # Latest biometrics
    latest_hr_bpm: int | None = None
    latest_hr_ts_utc: int | None = None
    latest_hr_source: str | None = None

    latest_stress: int | None = None
    latest_stress_zone: str | None = None
    latest_stress_ts_utc: int | None = None

    latest_spo2: int | None = None
    latest_spo2_min: int | None = None
    latest_spo2_max: int | None = None
    latest_spo2_ts_utc: int | None = None
    latest_spo2_source: str | None = None

    # Sleep & Activity detection
    sleep_detected: bool = False
    sleep_attributes: dict[str, Any] = Field(default_factory=dict)

    activity_detected: bool = False
    activity_attributes: dict[str, Any] = Field(default_factory=dict)

    # Last sync status
    last_sync_ts_utc: int | None = None
    last_sync_status: str | None = None
    last_sync_run_id: int | None = None
    last_sync_error: str | None = None


def evaluate_watch_snapshot(
    session: Session,
    device_mac: str,
    now_utc: int,
    settings: StateThresholds | None = None,
    user_id: int | None = None,
) -> WatchStateSnapshot:
    """Query the shared watch database and compute all derived states cleanly."""
    if settings is None:
        settings = DefaultStateThresholds()
    snap = WatchStateSnapshot(evaluated_at_utc=now_utc)

    # 1. Battery & Charging (0x03)
    latest_bat = session.execute(
        select(BatteryReading)
        .where(BatteryReading.device_mac == device_mac)
        .order_by(desc(BatteryReading.recorded_ts_utc))
        .limit(1)
    ).scalar_one_or_none()
    if latest_bat is not None:
        snap.battery_pct = int(latest_bat.level_pct)
        snap.battery_ts_utc = int(latest_bat.recorded_ts_utc)
        snap.is_charging = bool(latest_bat.is_charging)
        snap.low_battery = (snap.battery_pct <= settings.low_battery_pct) and (not snap.is_charging)
        snap.full_charge = (snap.battery_pct == 100) and snap.is_charging

    # 2. Latest Heart Rate (5m history vs point measurements)
    hr5m_stmt = select(HeartRate5m).where(HeartRate5m.source_device_mac == device_mac)
    hr_pt_stmt = select(PointMeasurement).where(
        PointMeasurement.source_device_mac == device_mac,
        PointMeasurement.metric_type == "hr",
    )
    if user_id is not None:
        hr5m_stmt = hr5m_stmt.where(HeartRate5m.user_id == user_id)
        hr_pt_stmt = hr_pt_stmt.where(PointMeasurement.user_id == user_id)
    latest_hr_5m = session.execute(
        hr5m_stmt.order_by(desc(HeartRate5m.bucket_ts_utc)).limit(1)
    ).scalar_one_or_none()
    latest_hr_pt = session.execute(
        hr_pt_stmt.order_by(desc(PointMeasurement.measured_ts_utc)).limit(1)
    ).scalar_one_or_none()

    hr_candidates: list[tuple[int, int, str]] = []
    if latest_hr_5m is not None:
        hr_candidates.append((int(latest_hr_5m.bucket_ts_utc), int(latest_hr_5m.bpm), "hr_5m"))
    if latest_hr_pt is not None:
        hr_candidates.append(
            (int(latest_hr_pt.measured_ts_utc), int(round(latest_hr_pt.value)), latest_hr_pt.source)
        )
    if hr_candidates:
        ts, bpm, src = max(hr_candidates, key=lambda x: x[0])
        snap.latest_hr_ts_utc = ts
        snap.latest_hr_bpm = bpm
        snap.latest_hr_source = src

    # 3. Derived Wear State (offline: not charging + recent valid HR sample)
    if snap.is_charging is True:
        snap.worn = False
        snap.worn_attributes = {
            "reason": "charging",
            "latest_hr_bpm": snap.latest_hr_bpm,
            "latest_hr_at": _utc_iso(snap.latest_hr_ts_utc),
        }
    elif snap.latest_hr_ts_utc is not None:
        age_sec = max(0, now_utc - snap.latest_hr_ts_utc)
        is_recent = age_sec <= settings.worn_max_age_min * 60
        snap.worn = is_recent
        snap.worn_attributes = {
            "reason": "recent_hr" if is_recent else "stale_hr",
            "hr_age_min": round(age_sec / 60.0, 1),
            "latest_hr_bpm": snap.latest_hr_bpm,
            "latest_hr_at": _utc_iso(snap.latest_hr_ts_utc),
        }
    else:
        snap.worn = False
        snap.worn_attributes = {"reason": "no_hr_data"}

    # 4. Latest Stress (30m history)
    stress_stmt = select(Stress30m).where(Stress30m.source_device_mac == device_mac)
    if user_id is not None:
        stress_stmt = stress_stmt.where(Stress30m.user_id == user_id)
    latest_stress = session.execute(
        stress_stmt.order_by(desc(Stress30m.bucket_ts_utc)).limit(1)
    ).scalar_one_or_none()
    if latest_stress is not None:
        snap.latest_stress = int(latest_stress.stress_value)
        snap.latest_stress_zone = _stress_zone(snap.latest_stress)
        snap.latest_stress_ts_utc = int(latest_stress.bucket_ts_utc)

    # 5. Latest SpO2 (hourly vs manual/live point measurement)
    spo2_hr_stmt = select(SpO2Hourly).where(SpO2Hourly.source_device_mac == device_mac)
    spo2_pt_stmt = select(PointMeasurement).where(
        PointMeasurement.source_device_mac == device_mac,
        PointMeasurement.metric_type == "spo2",
    )
    if user_id is not None:
        spo2_hr_stmt = spo2_hr_stmt.where(SpO2Hourly.user_id == user_id)
        spo2_pt_stmt = spo2_pt_stmt.where(PointMeasurement.user_id == user_id)
    latest_spo2_hr = session.execute(
        spo2_hr_stmt.order_by(desc(SpO2Hourly.bucket_ts_utc)).limit(1)
    ).scalar_one_or_none()
    latest_spo2_pt = session.execute(
        spo2_pt_stmt.order_by(desc(PointMeasurement.measured_ts_utc)).limit(1)
    ).scalar_one_or_none()

    hr_ts = int(latest_spo2_hr.bucket_ts_utc) if latest_spo2_hr is not None else -1
    pt_ts = int(latest_spo2_pt.measured_ts_utc) if latest_spo2_pt is not None else -1
    if pt_ts >= hr_ts and latest_spo2_pt is not None:
        val = int(round(latest_spo2_pt.value))
        snap.latest_spo2 = val
        snap.latest_spo2_min = val
        snap.latest_spo2_max = val
        snap.latest_spo2_ts_utc = pt_ts
        snap.latest_spo2_source = latest_spo2_pt.source
    elif latest_spo2_hr is not None:
        snap.latest_spo2 = int(latest_spo2_hr.max_spo2)
        snap.latest_spo2_min = int(latest_spo2_hr.min_spo2)
        snap.latest_spo2_max = int(latest_spo2_hr.max_spo2)
        snap.latest_spo2_ts_utc = hr_ts
        snap.latest_spo2_source = "spo2_hourly"

    # 6. Sleep Detection (latest sleep_sessions record)
    sleep_stmt = select(SleepSession).where(SleepSession.source_device_mac == device_mac)
    if user_id is not None:
        sleep_stmt = sleep_stmt.where(SleepSession.user_id == user_id)
    latest_sleep = session.execute(
        sleep_stmt.order_by(desc(SleepSession.end_ts_utc)).limit(1)
    ).scalar_one_or_none()
    if latest_sleep is not None:
        end_age_sec = now_utc - int(latest_sleep.end_ts_utc)
        in_session = int(latest_sleep.start_ts_utc) <= now_utc <= int(latest_sleep.end_ts_utc)
        recently_ended = 0 <= end_age_sec <= settings.sleep_recent_window_min * 60
        snap.sleep_detected = in_session or recently_ended
        snap.sleep_attributes = {
            "local_date": latest_sleep.local_date,
            "is_nap": bool(latest_sleep.is_nap),
            "start_at": _utc_iso(int(latest_sleep.start_ts_utc)),
            "end_at": _utc_iso(int(latest_sleep.end_ts_utc)),
            "total_min": int(latest_sleep.total_min),
            "deep_min": int(latest_sleep.deep_min),
            "light_min": int(latest_sleep.light_min),
            "rem_min": int(latest_sleep.rem_min),
            "awake_min": int(latest_sleep.awake_min),
        }

    # 7. Activity Detection (latest activity_15m bucket + today's summary)
    act_stmt = select(Activity15m).where(Activity15m.source_device_mac == device_mac)
    daily_stmt = select(DailyActivitySummary).where(
        DailyActivitySummary.source_device_mac == device_mac
    )
    if user_id is not None:
        act_stmt = act_stmt.where(Activity15m.user_id == user_id)
        daily_stmt = daily_stmt.where(DailyActivitySummary.user_id == user_id)
    latest_act = session.execute(
        act_stmt.order_by(desc(Activity15m.bucket_ts_utc)).limit(1)
    ).scalar_one_or_none()
    latest_daily = session.execute(
        daily_stmt.order_by(desc(DailyActivitySummary.local_date)).limit(1)
    ).scalar_one_or_none()

    if latest_act is not None:
        act_age_sec = max(0, now_utc - int(latest_act.bucket_ts_utc))
        is_recent_act = act_age_sec <= settings.activity_recent_window_min * 60
        snap.activity_detected = is_recent_act and (
            int(latest_act.steps) >= settings.activity_step_threshold
        )
        snap.activity_attributes = {
            "slot_at": _utc_iso(int(latest_act.bucket_ts_utc)),
            "slot_steps": int(latest_act.steps),
            "slot_calories": int(latest_act.calories),
            "slot_distance_m": int(latest_act.distance_m),
            "slot_age_min": round(act_age_sec / 60.0, 1),
        }
    if latest_daily is not None:
        snap.activity_attributes.update(
            {
                "daily_date": latest_daily.local_date,
                "daily_total_steps": int(latest_daily.total_steps),
                "daily_running_steps": int(latest_daily.running_steps),
                "daily_calories": int(latest_daily.calories),
                "daily_distance_m": int(latest_daily.distance_m),
                "daily_active_min": int(latest_daily.active_seconds // 60),
            }
        )

    # 8. Last Sync Run
    latest_run = session.execute(
        select(SyncRun)
        .where(SyncRun.device_mac == device_mac)
        .order_by(desc(SyncRun.started_utc))
        .limit(1)
    ).scalar_one_or_none()
    if latest_run is not None:
        snap.last_sync_run_id = int(latest_run.run_id)
        snap.last_sync_status = latest_run.status
        snap.last_sync_ts_utc = int(latest_run.finished_utc or latest_run.started_utc)
        snap.last_sync_error = latest_run.error_message

    return snap

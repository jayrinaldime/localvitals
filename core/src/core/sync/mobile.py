"""Offline-first bidirectional mobile sync protocol (Phone <-> Server).

Provides conflict-safe push/pull synchronization for:
- User-editable records (`daily_notes`, `body_weight_logs`, `body_height_logs`,
  `desired_device_configs`) using `client_uuid` / natural keys, `updated_utc` LWW,
  `deleted_utc` tombstones, and non-destructive field-level merge for `daily_notes`.
- Away-from-home watch telemetry pushed from Android BLE via idempotent `WatchRepository`
  upserts + automatic server-side Energy Score recomputation.
- Configurable rolling retention pulls (`30..1095` days) of daily rollups, Energy Scores,
  and intraday telemetry.
"""

from __future__ import annotations

import datetime as dt
import time
from typing import Literal, TypeVar

from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.discovery import normalize_mac
from core.db.connection import get_sync_version_token
from core.db.models import (
    Activity15m,
    BatteryReading,
    BodyHeightLog,
    BodyWeightLog,
    DailyNote,
    DesiredDeviceConfig,
    Device,
    DeviceAssignment,
    DeviceConfig,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    MobileSyncClient,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncRun,
    User,
)
from core.db.repository import WatchRepository
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import DailyMetricRow
from core.schemas import (
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    PointMeasurementDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
    Stress30mDTO,
)

MOBILE_SYNC_SCHEMA_VERSION = 1


class _SyncModel(BaseModel):
    model_config = ConfigDict(extra="ignore")


# ------------------------------------------------------------------
# Sync Item Contracts
# ------------------------------------------------------------------


class MobileDailyNoteItem(_SyncModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    actual_sleep_start: str | None = None
    actual_sleep_end: str | None = None
    actual_sleep_quality: int | None = Field(default=None, ge=1, le=5)
    nap_windows_json: str | None = None
    tags_json: str | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyWeightItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    measured_ts_utc: int
    weight_kg: float = Field(gt=0.0, le=500.0)
    body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    source: Literal["manual", "ble_scale", "import"] = "manual"
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyHeightItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    measured_ts_utc: int
    height_cm: float = Field(gt=0.0, le=300.0)
    source: Literal["manual", "import"] = "manual"
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileDesiredConfigItem(_SyncModel):
    device_mac: str = Field(min_length=4, max_length=32)
    config_key: str = Field(min_length=1, max_length=64)
    config_json: str
    updated_utc: int
    applied_utc: int | None = None
    deleted_utc: int | None = None


class MobileDeviceConfigItem(_SyncModel):
    device_mac: str
    config_key: str
    config_json: str
    raw_hex: str | None = None
    updated_utc: int


class MobileTelemetryPush(_SyncModel):
    source_device_mac: str = Field(min_length=4, max_length=32)
    tz_offset_min: int = Field(default=0, ge=-720, le=840)
    heart_rate_5m: list[HeartRate5mDTO] = Field(default_factory=list)
    activity_15m: list[Activity15mDTO] = Field(default_factory=list)
    daily_activity_summary: list[DailyActivitySummaryDTO] = Field(default_factory=list)
    spo2_hourly: list[SpO2HourlyDTO] = Field(default_factory=list)
    stress_30m: list[Stress30mDTO] = Field(default_factory=list)
    hrv_30m: list[HRV30mDTO] = Field(default_factory=list)
    sleep_sessions: list[SleepSessionDTO] = Field(default_factory=list)
    point_measurements: list[PointMeasurementDTO] = Field(default_factory=list)
    battery_readings: list[BatteryReadingDTO] = Field(default_factory=list)
    device_configs: list[MobileDeviceConfigItem] = Field(default_factory=list)


class MobileSyncPushRequest(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    client_id: str = Field(min_length=3, max_length=64)
    device_label: str | None = Field(default=None, max_length=128)
    app_version: str | None = Field(default=None, max_length=64)
    daily_notes: list[MobileDailyNoteItem] = Field(default_factory=list)
    body_weight_logs: list[MobileBodyWeightItem] = Field(default_factory=list)
    body_height_logs: list[MobileBodyHeightItem] = Field(default_factory=list)
    desired_device_configs: list[MobileDesiredConfigItem] = Field(default_factory=list)
    telemetry: MobileTelemetryPush | None = None


class MobileSyncPushResponse(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    server_utc: int
    sync_version: str
    accepted_counts: dict[str, int]
    conflicts_resolved: int
    energy_dates_recomputed: list[str]


class MobileAssignedWatch(_SyncModel):
    device_mac: str
    name: str | None = None
    label: str | None = None
    firmware_rev: str | None = None
    hardware_rev: str | None = None
    priority: int = 100
    last_sync_utc: int | None = None


class MobileProfileSnapshot(_SyncModel):
    user_id: int
    slug: str
    display_name: str
    timezone: str
    unit_system: str
    birth_year: int | None = None
    sex: str | None = None
    height_cm: float | None = None
    avatar_updated_utc: int | None = None
    assigned_watches: list[MobileAssignedWatch] = Field(default_factory=list)


class MobileEnergyScoreItem(_SyncModel):
    local_date: str
    slot_index: int
    score: int
    delta: float
    driver: str
    computed_utc: int


class MobileHeartRateItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    bpm: int


class MobileActivityItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    steps: int
    calories: int
    distance_m: int


class MobileSpO2Item(_SyncModel):
    source_device_mac: str
    local_date: str
    hour_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    min_spo2: int
    max_spo2: int


class MobileStressItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    stress_value: int


class MobileHRVItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    hrv_ms: int


class MobileSleepSegmentItem(_SyncModel):
    seq_index: int
    stage: str
    raw_stage_code: int
    start_ts_utc: int
    duration_min: int


class MobileSleepSessionItem(_SyncModel):
    source_device_mac: str
    local_date: str
    is_nap: bool
    start_ts_utc: int
    end_ts_utc: int
    tz_offset_min: int
    total_min: int
    deep_min: int
    light_min: int
    rem_min: int
    awake_min: int
    segments: list[MobileSleepSegmentItem] = Field(default_factory=list)


class MobileBatteryItem(_SyncModel):
    device_mac: str
    recorded_ts_utc: int
    level_pct: int
    is_charging: bool
    source: str


class MobileSyncPullResponse(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    server_utc: int
    sync_version: str
    retention_days: int
    since_utc: int
    has_more: bool = False
    next_cursor: str | None = None
    profile: MobileProfileSnapshot
    daily_notes: list[MobileDailyNoteItem] = Field(default_factory=list)
    body_weight_logs: list[MobileBodyWeightItem] = Field(default_factory=list)
    body_height_logs: list[MobileBodyHeightItem] = Field(default_factory=list)
    desired_device_configs: list[MobileDesiredConfigItem] = Field(default_factory=list)
    device_configs: list[MobileDeviceConfigItem] = Field(default_factory=list)
    daily_rollups: list[DailyMetricRow] = Field(default_factory=list)
    energy_scores_5m: list[MobileEnergyScoreItem] = Field(default_factory=list)
    heart_rate_5m: list[MobileHeartRateItem] = Field(default_factory=list)
    activity_15m: list[MobileActivityItem] = Field(default_factory=list)
    spo2_hourly: list[MobileSpO2Item] = Field(default_factory=list)
    stress_30m: list[MobileStressItem] = Field(default_factory=list)
    hrv_30m: list[MobileHRVItem] = Field(default_factory=list)
    sleep_sessions: list[MobileSleepSessionItem] = Field(default_factory=list)
    battery_readings: list[MobileBatteryItem] = Field(default_factory=list)


# ------------------------------------------------------------------
# Helpers
# ------------------------------------------------------------------


def _touch_client(
    sess: Session,
    *,
    client_id: str,
    user_id: int,
    device_label: str | None,
    app_version: str | None,
    now_utc: int,
    is_push: bool,
) -> None:
    row = sess.get(MobileSyncClient, client_id)
    if row is None:
        row = MobileSyncClient(
            client_id=client_id,
            user_id=user_id,
            device_label=device_label,
            app_version=app_version,
            last_push_utc=now_utc if is_push else None,
            last_pull_utc=None if is_push else now_utc,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(row)
    else:
        row.user_id = user_id
        if device_label is not None:
            row.device_label = device_label
        if app_version is not None:
            row.app_version = app_version
        if is_push:
            row.last_push_utc = now_utc
        else:
            row.last_pull_utc = now_utc
        row.updated_utc = now_utc


_T = TypeVar("_T")


def _merge_nullable(
    existing_val: _T | None,
    incoming_val: _T | None,
    incoming_is_newer: bool,
) -> tuple[_T | None, bool]:
    """Non-destructive field merge: keep single non-null side, else newest updated_utc wins."""
    if existing_val is None:
        return incoming_val, False
    if incoming_val is None:
        return existing_val, False
    if existing_val == incoming_val:
        return existing_val, False
    return (incoming_val if incoming_is_newer else existing_val), True


def _merge_daily_note(existing: DailyNote, incoming: MobileDailyNoteItem) -> int:
    """Merge an incoming mobile note into an existing server row; returns conflict count."""
    conflicts = 0
    incoming_is_newer = incoming.updated_utc >= existing.updated_utc

    if incoming.deleted_utc is not None:
        if incoming.updated_utc >= existing.updated_utc:
            existing.deleted_utc = incoming.deleted_utc
            existing.updated_utc = incoming.updated_utc
        else:
            conflicts += 1
        return conflicts

    if existing.deleted_utc is not None:
        if incoming.updated_utc > existing.deleted_utc:
            existing.actual_sleep_start = incoming.actual_sleep_start
            existing.actual_sleep_end = incoming.actual_sleep_end
            existing.actual_sleep_quality = incoming.actual_sleep_quality
            existing.nap_windows_json = incoming.nap_windows_json
            existing.tags_json = incoming.tags_json
            existing.notes = incoming.notes.strip()
            existing.deleted_utc = None
            existing.updated_utc = incoming.updated_utc
        else:
            conflicts += 1
        return conflicts

    for attr in (
        "actual_sleep_start",
        "actual_sleep_end",
        "actual_sleep_quality",
        "nap_windows_json",
        "tags_json",
    ):
        merged, conflicted = _merge_nullable(
            getattr(existing, attr),
            getattr(incoming, attr),
            incoming_is_newer,
        )
        setattr(existing, attr, merged)
        if conflicted:
            conflicts += 1

    in_notes = incoming.notes.strip()
    ex_notes = existing.notes.strip()
    if not ex_notes and in_notes:
        existing.notes = in_notes
    elif ex_notes and in_notes and ex_notes != in_notes:
        if incoming_is_newer:
            existing.notes = in_notes
        conflicts += 1

    existing.updated_utc = max(existing.updated_utc, incoming.updated_utc)
    return conflicts


# ------------------------------------------------------------------
# Push & Pull Execution
# ------------------------------------------------------------------


def apply_mobile_push(
    repo: WatchRepository,
    user_id: int,
    payload: MobileSyncPushRequest,
    *,
    now_utc: int | None = None,
) -> MobileSyncPushResponse:
    """Apply a mobile push batch atomically and recompute Energy Score for affected dates."""
    server_utc = now_utc if now_utc is not None else int(time.time())
    accepted: dict[str, int] = {
        "daily_notes": 0,
        "body_weight_logs": 0,
        "body_height_logs": 0,
        "desired_device_configs": 0,
        "telemetry_rows": 0,
    }
    conflicts = 0
    height_changed = False

    with repo.session() as sess, sess.begin():
        # 1. Daily Notes (LWW + non-destructive field merge)
        for item in payload.daily_notes:
            existing_note = sess.get(DailyNote, (user_id, item.local_date))
            if existing_note is None:
                sess.add(
                    DailyNote(
                        user_id=user_id,
                        local_date=item.local_date,
                        actual_sleep_start=item.actual_sleep_start,
                        actual_sleep_end=item.actual_sleep_end,
                        actual_sleep_quality=item.actual_sleep_quality,
                        nap_windows_json=item.nap_windows_json,
                        tags_json=item.tags_json,
                        notes=item.notes.strip(),
                        created_utc=item.created_utc,
                        updated_utc=item.updated_utc,
                        deleted_utc=item.deleted_utc,
                    )
                )
                accepted["daily_notes"] += 1
            else:
                conflicts += _merge_daily_note(existing_note, item)
                accepted["daily_notes"] += 1

        # 2. Body Weight Logs (keyed by user_id + client_uuid, LWW + tombstones)
        for w_item in payload.body_weight_logs:
            existing_w = sess.execute(
                select(BodyWeightLog).where(
                    BodyWeightLog.user_id == user_id,
                    BodyWeightLog.client_uuid == w_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_w is None:
                sess.add(
                    BodyWeightLog(
                        user_id=user_id,
                        client_uuid=w_item.client_uuid,
                        local_date=w_item.local_date,
                        measured_ts_utc=w_item.measured_ts_utc,
                        weight_kg=round(float(w_item.weight_kg), 3),
                        body_fat_pct=(
                            round(float(w_item.body_fat_pct), 2)
                            if w_item.body_fat_pct is not None
                            else None
                        ),
                        source=w_item.source,
                        notes=w_item.notes.strip(),
                        created_utc=w_item.created_utc,
                        updated_utc=w_item.updated_utc,
                        deleted_utc=w_item.deleted_utc,
                    )
                )
                accepted["body_weight_logs"] += 1
            elif w_item.updated_utc >= existing_w.updated_utc:
                existing_w.local_date = w_item.local_date
                existing_w.measured_ts_utc = w_item.measured_ts_utc
                existing_w.weight_kg = round(float(w_item.weight_kg), 3)
                existing_w.body_fat_pct = (
                    round(float(w_item.body_fat_pct), 2)
                    if w_item.body_fat_pct is not None
                    else None
                )
                existing_w.source = w_item.source
                existing_w.notes = w_item.notes.strip()
                existing_w.updated_utc = w_item.updated_utc
                existing_w.deleted_utc = w_item.deleted_utc
                accepted["body_weight_logs"] += 1
            else:
                conflicts += 1

        # 3. Body Height Logs (keyed by user_id + client_uuid, LWW + tombstones)
        for h_item in payload.body_height_logs:
            existing_h = sess.execute(
                select(BodyHeightLog).where(
                    BodyHeightLog.user_id == user_id,
                    BodyHeightLog.client_uuid == h_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_h is None:
                sess.add(
                    BodyHeightLog(
                        user_id=user_id,
                        client_uuid=h_item.client_uuid,
                        local_date=h_item.local_date,
                        measured_ts_utc=h_item.measured_ts_utc,
                        height_cm=round(float(h_item.height_cm), 2),
                        source=h_item.source,
                        notes=h_item.notes.strip(),
                        created_utc=h_item.created_utc,
                        updated_utc=h_item.updated_utc,
                        deleted_utc=h_item.deleted_utc,
                    )
                )
                accepted["body_height_logs"] += 1
                height_changed = True
            elif h_item.updated_utc >= existing_h.updated_utc:
                existing_h.local_date = h_item.local_date
                existing_h.measured_ts_utc = h_item.measured_ts_utc
                existing_h.height_cm = round(float(h_item.height_cm), 2)
                existing_h.source = h_item.source
                existing_h.notes = h_item.notes.strip()
                existing_h.updated_utc = h_item.updated_utc
                existing_h.deleted_utc = h_item.deleted_utc
                accepted["body_height_logs"] += 1
                height_changed = True
            else:
                conflicts += 1

        if height_changed:
            sess.flush()
            repo._sync_user_latest_height(sess, user_id, server_utc)

        # 4. Desired Device Configs (only for watches actively assigned to this user)
        active_macs = set(
            sess.scalars(
                select(DeviceAssignment.device_mac).where(
                    DeviceAssignment.user_id == user_id,
                    DeviceAssignment.is_active == 1,
                )
            ).all()
        )
        for cfg in payload.desired_device_configs:
            mac = normalize_mac(cfg.device_mac)
            if mac not in active_macs:
                continue
            existing_cfg = sess.get(DesiredDeviceConfig, (mac, cfg.config_key))
            if existing_cfg is None:
                sess.add(
                    DesiredDeviceConfig(
                        device_mac=mac,
                        config_key=cfg.config_key,
                        config_json=cfg.config_json,
                        updated_utc=cfg.updated_utc,
                        applied_utc=cfg.applied_utc,
                        deleted_utc=cfg.deleted_utc,
                    )
                )
                accepted["desired_device_configs"] += 1
            elif cfg.updated_utc >= existing_cfg.updated_utc:
                existing_cfg.config_json = cfg.config_json
                existing_cfg.updated_utc = cfg.updated_utc
                existing_cfg.deleted_utc = cfg.deleted_utc
                accepted["desired_device_configs"] += 1
            else:
                conflicts += 1

        _touch_client(
            sess,
            client_id=payload.client_id,
            user_id=user_id,
            device_label=payload.device_label,
            app_version=payload.app_version,
            now_utc=server_utc,
            is_push=True,
        )

    # 5. Optional Watch Telemetry Push (idempotent natural-key upserts)
    affected_dates: set[str] = set()
    if payload.telemetry is not None:
        tel = payload.telemetry
        mac = normalize_mac(tel.source_device_mac)
        # Ensure device row exists so FK constraints pass cleanly
        with repo.session() as sess, sess.begin():
            if sess.get(Device, mac) is None:
                sess.add(
                    Device(
                        device_mac=mac,
                        name=None,
                        is_archived=0,
                        first_seen_utc=server_utc,
                        last_seen_utc=server_utc,
                    )
                )

        if tel.heart_rate_5m:
            st = repo.upsert_heart_rate_5m(
                tel.heart_rate_5m,
                fetched_raw=len(tel.heart_rate_5m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.heart_rate_5m)
        if tel.activity_15m:
            st = repo.upsert_activity_15m(
                tel.activity_15m,
                fetched_raw=len(tel.activity_15m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.activity_15m)
        if tel.daily_activity_summary:
            for summary_dto in tel.daily_activity_summary:
                st = repo.upsert_daily_summary(summary_dto, user_id=user_id)
                accepted["telemetry_rows"] += st.inserted + st.updated
                affected_dates.add(summary_dto.local_date)
        if tel.spo2_hourly:
            st = repo.upsert_spo2_hourly(
                tel.spo2_hourly,
                fetched_raw=len(tel.spo2_hourly),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.spo2_hourly)
        if tel.stress_30m:
            st = repo.upsert_stress_30m(
                tel.stress_30m,
                fetched_raw=len(tel.stress_30m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.stress_30m)
        if tel.hrv_30m:
            st = repo.upsert_hrv_30m(
                tel.hrv_30m,
                fetched_raw=len(tel.hrv_30m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.hrv_30m)
        if tel.sleep_sessions:
            st = repo.upsert_sleep_sessions(
                tel.sleep_sessions,
                fetched_raw=len(tel.sleep_sessions),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.sleep_sessions)
        if tel.point_measurements:
            st = repo.upsert_point_measurements(
                tel.point_measurements,
                fetched_raw=len(tel.point_measurements),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
        if tel.battery_readings:
            st = repo.upsert_battery_readings(tel.battery_readings)
            accepted["telemetry_rows"] += st.inserted + st.updated
        if tel.device_configs:
            with repo.session() as sess, sess.begin():
                for dc in tel.device_configs:
                    dc_mac = normalize_mac(dc.device_mac)
                    if dc_mac != mac:
                        continue
                    existing_dc = sess.get(DeviceConfig, (dc_mac, dc.config_key))
                    if existing_dc is None:
                        sess.add(
                            DeviceConfig(
                                device_mac=dc_mac,
                                config_key=dc.config_key,
                                config_json=dc.config_json,
                                raw_hex=dc.raw_hex,
                                updated_utc=dc.updated_utc,
                            )
                        )
                        accepted["telemetry_rows"] += 1
                    elif dc.updated_utc >= existing_dc.updated_utc:
                        existing_dc.config_json = dc.config_json
                        existing_dc.raw_hex = dc.raw_hex
                        existing_dc.updated_utc = dc.updated_utc
                        accepted["telemetry_rows"] += 1

    recomputed_dates: list[str] = []
    for d in sorted(affected_dates):
        compute_energy_score_for_date(repo, user_id=user_id, local_date=d, computed_utc=server_utc)
        recomputed_dates.append(d)

    with repo.session() as sess:
        sync_version = get_sync_version_token(sess, user_id=user_id)

    return MobileSyncPushResponse(
        server_utc=server_utc,
        sync_version=sync_version,
        accepted_counts=accepted,
        conflicts_resolved=conflicts,
        energy_dates_recomputed=recomputed_dates,
    )


def build_mobile_pull(
    session: Session,
    user_id: int,
    *,
    since_utc: int = 0,
    retention_days: int = 30,
    include_intraday: bool = True,
    cursor: str | None = None,
    page_days: int | None = None,
    now_utc: int | None = None,
    write_repo: WatchRepository | None = None,
    client_id: str | None = None,
    device_label: str | None = None,
    app_version: str | None = None,
) -> MobileSyncPullResponse:
    """Build a delta + rolling-retention pull snapshot for a mobile companion client."""
    server_utc = now_utc if now_utc is not None else int(time.time())
    user = session.get(User, user_id)
    if user is None:
        raise ValueError(f"User {user_id} not found")

    today = dt.datetime.now(dt.UTC).date()
    retention_start_dt = today - dt.timedelta(days=max(1, retention_days) - 1)
    start_date = retention_start_dt.isoformat()
    end_date = today.isoformat()

    is_continuation_page = cursor is not None
    if page_days is not None or cursor is not None:
        chunk_span = max(1, page_days or 30)
        chunk_end_dt = dt.date.fromisoformat(cursor) if cursor is not None else today
        if chunk_end_dt > today:
            chunk_end_dt = today
        chunk_start_dt = max(retention_start_dt, chunk_end_dt - dt.timedelta(days=chunk_span - 1))
        has_more = chunk_start_dt > retention_start_dt
        next_cursor = (chunk_start_dt - dt.timedelta(days=1)).isoformat() if has_more else None
    else:
        chunk_start_dt = retention_start_dt
        chunk_end_dt = today
        has_more = False
        next_cursor = None

    chunk_start_date = chunk_start_dt.isoformat()
    chunk_end_date = chunk_end_dt.isoformat()

    # Profile + assigned watches
    assign_rows = session.execute(
        select(DeviceAssignment, Device)
        .join(Device, Device.device_mac == DeviceAssignment.device_mac)
        .where(
            DeviceAssignment.user_id == user_id,
            DeviceAssignment.is_active == 1,
            Device.is_archived == 0,
        )
        .order_by(DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc())
    ).all()
    active_macs = [dev.device_mac for _, dev in assign_rows]
    last_sync_by_mac: dict[str, int | None] = {}
    if active_macs:
        sync_rows = session.execute(
            select(SyncRun.device_mac, func.max(SyncRun.finished_utc))
            .where(
                SyncRun.device_mac.in_(active_macs),
                SyncRun.status.in_(("completed", "partial")),
            )
            .group_by(SyncRun.device_mac)
        ).all()
        last_sync_by_mac = {mac: ts for mac, ts in sync_rows}

    assigned_watches = [
        MobileAssignedWatch(
            device_mac=dev.device_mac,
            name=dev.name,
            label=assign.label,
            firmware_rev=dev.firmware_rev,
            hardware_rev=dev.hardware_rev,
            priority=assign.priority,
            last_sync_utc=last_sync_by_mac.get(dev.device_mac),
        )
        for assign, dev in assign_rows
    ]

    profile = MobileProfileSnapshot(
        user_id=user.user_id,
        slug=user.slug,
        display_name=user.display_name,
        timezone=user.timezone,
        unit_system=user.unit_system,
        birth_year=user.birth_year,
        sex=user.sex,
        height_cm=user.height_cm,
        avatar_updated_utc=user.avatar_updated_utc,
        assigned_watches=assigned_watches,
    )

    # Delta user-editable records & daily rollups are sent on page 1 (skipped on continuation pages)
    daily_notes: list[MobileDailyNoteItem] = []
    body_weight_logs: list[MobileBodyWeightItem] = []
    body_height_logs: list[MobileBodyHeightItem] = []
    desired_configs: list[MobileDesiredConfigItem] = []
    actual_configs: list[MobileDeviceConfigItem] = []
    daily_rollups: list[DailyMetricRow] = []

    if not is_continuation_page:
        notes_rows = session.scalars(
            select(DailyNote).where(
                DailyNote.user_id == user_id,
                DailyNote.updated_utc > since_utc,
            )
        ).all()
        daily_notes = [
            MobileDailyNoteItem(
                local_date=r.local_date,
                actual_sleep_start=r.actual_sleep_start,
                actual_sleep_end=r.actual_sleep_end,
                actual_sleep_quality=r.actual_sleep_quality,
                nap_windows_json=r.nap_windows_json,
                tags_json=r.tags_json,
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in notes_rows
        ]

        weight_rows = session.scalars(
            select(BodyWeightLog).where(
                BodyWeightLog.user_id == user_id,
                BodyWeightLog.updated_utc > since_utc,
                BodyWeightLog.client_uuid.is_not(None),
            )
        ).all()
        body_weight_logs = [
            MobileBodyWeightItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                measured_ts_utc=r.measured_ts_utc,
                weight_kg=r.weight_kg,
                body_fat_pct=r.body_fat_pct,
                source=r.source,  # type: ignore[arg-type]
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in weight_rows
        ]

        height_rows = session.scalars(
            select(BodyHeightLog).where(
                BodyHeightLog.user_id == user_id,
                BodyHeightLog.updated_utc > since_utc,
                BodyHeightLog.client_uuid.is_not(None),
            )
        ).all()
        body_height_logs = [
            MobileBodyHeightItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                measured_ts_utc=r.measured_ts_utc,
                height_cm=r.height_cm,
                source=r.source,  # type: ignore[arg-type]
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in height_rows
        ]

        if active_macs:
            desired_rows = session.scalars(
                select(DesiredDeviceConfig).where(
                    DesiredDeviceConfig.device_mac.in_(active_macs),
                    DesiredDeviceConfig.updated_utc > since_utc,
                )
            ).all()
            desired_configs = [
                MobileDesiredConfigItem(
                    device_mac=r.device_mac,
                    config_key=r.config_key,
                    config_json=r.config_json,
                    updated_utc=r.updated_utc,
                    applied_utc=r.applied_utc,
                    deleted_utc=r.deleted_utc,
                )
                for r in desired_rows
            ]
            cfg_rows = session.scalars(
                select(DeviceConfig).where(
                    DeviceConfig.device_mac.in_(active_macs),
                    DeviceConfig.updated_utc > since_utc,
                )
            ).all()
            actual_configs = [
                MobileDeviceConfigItem(
                    device_mac=r.device_mac,
                    config_key=r.config_key,
                    config_json=r.config_json,
                    raw_hex=r.raw_hex,
                    updated_utc=r.updated_utc,
                )
                for r in cfg_rows
            ]

        # Daily rollups across the configured retention window
        daily_rollups = query_daily_rollups(
            session, user_id=user_id, start_date=start_date, end_date=end_date
        )

    energy_rows = session.scalars(
        select(EnergyScore5m).where(
            EnergyScore5m.user_id == user_id,
            EnergyScore5m.local_date >= chunk_start_date,
            EnergyScore5m.local_date <= chunk_end_date,
            EnergyScore5m.computed_utc > since_utc,
        )
    ).all()
    energy_scores_5m = [
        MobileEnergyScoreItem(
            local_date=r.local_date,
            slot_index=r.slot_index,
            score=r.score,
            delta=r.delta,
            driver=r.driver,
            computed_utc=r.computed_utc,
        )
        for r in energy_rows
    ]

    hr_items: list[MobileHeartRateItem] = []
    act_items: list[MobileActivityItem] = []
    spo2_items: list[MobileSpO2Item] = []
    stress_items: list[MobileStressItem] = []
    hrv_items: list[MobileHRVItem] = []
    sleep_items: list[MobileSleepSessionItem] = []
    batt_items: list[MobileBatteryItem] = []

    if include_intraday:
        # For incremental pulls, re-fetch buckets from since_utc - 24h to cover late watch syncs
        intraday_min_ts = max(0, since_utc - 86400) if since_utc > 0 else 0

        hr_rows = session.scalars(
            select(HeartRate5m).where(
                HeartRate5m.user_id == user_id,
                HeartRate5m.local_date >= chunk_start_date,
                HeartRate5m.local_date <= chunk_end_date,
                HeartRate5m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        hr_items = [
            MobileHeartRateItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                bpm=r.bpm,
            )
            for r in hr_rows
        ]

        act_rows = session.scalars(
            select(Activity15m).where(
                Activity15m.user_id == user_id,
                Activity15m.local_date >= chunk_start_date,
                Activity15m.local_date <= chunk_end_date,
                Activity15m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        act_items = [
            MobileActivityItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                steps=r.steps,
                calories=r.calories,
                distance_m=r.distance_m,
            )
            for r in act_rows
        ]

        spo2_rows = session.scalars(
            select(SpO2Hourly).where(
                SpO2Hourly.user_id == user_id,
                SpO2Hourly.local_date >= chunk_start_date,
                SpO2Hourly.local_date <= chunk_end_date,
                SpO2Hourly.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        spo2_items = [
            MobileSpO2Item(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                hour_index=r.hour_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                min_spo2=r.min_spo2,
                max_spo2=r.max_spo2,
            )
            for r in spo2_rows
        ]

        stress_rows = session.scalars(
            select(Stress30m).where(
                Stress30m.user_id == user_id,
                Stress30m.local_date >= chunk_start_date,
                Stress30m.local_date <= chunk_end_date,
                Stress30m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        stress_items = [
            MobileStressItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                stress_value=r.stress_value,
            )
            for r in stress_rows
        ]

        hrv_rows = session.scalars(
            select(HRV30m).where(
                HRV30m.user_id == user_id,
                HRV30m.local_date >= chunk_start_date,
                HRV30m.local_date <= chunk_end_date,
                HRV30m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        hrv_items = [
            MobileHRVItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                hrv_ms=r.hrv_ms,
            )
            for r in hrv_rows
        ]

        sleep_rows = session.scalars(
            select(SleepSession).where(
                SleepSession.user_id == user_id,
                SleepSession.local_date >= chunk_start_date,
                SleepSession.local_date <= chunk_end_date,
                SleepSession.end_ts_utc >= intraday_min_ts,
            )
        ).all()
        if sleep_rows:
            s_ids = [s.session_id for s in sleep_rows]
            seg_rows = session.scalars(
                select(SleepSegment)
                .where(SleepSegment.session_id.in_(s_ids))
                .order_by(SleepSegment.session_id.asc(), SleepSegment.seq_index.asc())
            ).all()
            segs_by_id: dict[int, list[MobileSleepSegmentItem]] = {}
            for seg in seg_rows:
                segs_by_id.setdefault(seg.session_id, []).append(
                    MobileSleepSegmentItem(
                        seq_index=seg.seq_index,
                        stage=seg.stage,
                        raw_stage_code=seg.raw_stage_code,
                        start_ts_utc=seg.start_ts_utc,
                        duration_min=seg.duration_min,
                    )
                )
            sleep_items = [
                MobileSleepSessionItem(
                    source_device_mac=s.source_device_mac,
                    local_date=s.local_date,
                    is_nap=bool(s.is_nap),
                    start_ts_utc=s.start_ts_utc,
                    end_ts_utc=s.end_ts_utc,
                    tz_offset_min=s.tz_offset_min,
                    total_min=s.total_min,
                    deep_min=s.deep_min,
                    light_min=s.light_min,
                    rem_min=s.rem_min,
                    awake_min=s.awake_min,
                    segments=segs_by_id.get(s.session_id, []),
                )
                for s in sleep_rows
            ]

        if active_macs and not is_continuation_page:
            min_batt_ts = max(
                intraday_min_ts,
                int(
                    dt.datetime.combine(
                        today - dt.timedelta(days=max(1, retention_days)),
                        dt.time.min,
                        tzinfo=dt.UTC,
                    ).timestamp()
                ),
            )
            batt_rows = session.scalars(
                select(BatteryReading).where(
                    BatteryReading.device_mac.in_(active_macs),
                    BatteryReading.recorded_ts_utc >= min_batt_ts,
                )
            ).all()
            batt_items = [
                MobileBatteryItem(
                    device_mac=b.device_mac,
                    recorded_ts_utc=b.recorded_ts_utc,
                    level_pct=b.level_pct,
                    is_charging=bool(b.is_charging),
                    source=b.source,
                )
                for b in batt_rows
            ]

    if write_repo is not None and client_id:
        with write_repo.session() as w_sess, w_sess.begin():
            _touch_client(
                w_sess,
                client_id=client_id,
                user_id=user_id,
                device_label=device_label,
                app_version=app_version,
                now_utc=server_utc,
                is_push=False,
            )

    sync_version = get_sync_version_token(session, user_id=user_id)
    return MobileSyncPullResponse(
        server_utc=server_utc,
        sync_version=sync_version,
        retention_days=retention_days,
        since_utc=since_utc,
        has_more=has_more,
        next_cursor=next_cursor,
        profile=profile,
        daily_notes=daily_notes,
        body_weight_logs=body_weight_logs,
        body_height_logs=body_height_logs,
        desired_device_configs=desired_configs,
        device_configs=actual_configs,
        daily_rollups=daily_rollups,
        energy_scores_5m=energy_scores_5m,
        heart_rate_5m=hr_items,
        activity_15m=act_items,
        spo2_hourly=spo2_items,
        stress_30m=stress_items,
        hrv_30m=hrv_items,
        sleep_sessions=sleep_items,
        battery_readings=batt_items,
    )

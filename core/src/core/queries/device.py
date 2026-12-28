"""Device metadata, multi-watch ownership, battery history, sync audit logs, and alert queries."""

from __future__ import annotations

import datetime as dt
import json
import logging
from typing import Any, Literal

from sqlalchemy import desc, func, select, text
from sqlalchemy.orm import Session, selectinload

from core.ble.discovery import normalize_mac
from core.ble.secret_store import DeviceSecretStore
from core.ble.wearables.hk13 import DRIVER_ID_QCWIRELESS_HK13, HK13_CONFIG_SCHEMA
from core.ble.wearables.registry import WearableDriverRegistry
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.db.models import (
    BatteryReading,
    DesiredDeviceConfig,
    Device,
    DeviceAlarm,
    DeviceAlert,
    DeviceAssignment,
    DeviceConfig,
    SyncRun,
    User,
)
from core.protocol.settings import (
    CONFIG_KEY_HR,
    CONFIG_KEY_HRV,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
    sensor_configs_match,
)
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import (
    AlertData,
    AssignedDeviceSummary,
    BatterySnapshot,
    ConfigSyncState,
    DeviceAlarmItem,
    DeviceConfigItem,
    DeviceStatusResponse,
    DeviceSummary,
    DynamicConfigFieldEntry,
    HRConfigEntry,
    HRConfigValues,
    MetaResponse,
    SimpleSensorConfigEntry,
    SimpleSensorConfigValues,
    SyncDomainLogItem,
    SyncRunItem,
    UserProfileSummary,
    WatchConfigResponse,
    resolve_profile_units,
)

_LOG = logging.getLogger(__name__)
_WEARABLE_REGISTRY = WearableDriverRegistry()


def resolve_device_driver_id(device: Device | None) -> str:
    if device is None or not device.driver_id:
        return DRIVER_ID_QCWIRELESS_HK13
    return device.driver_id.strip().lower()


def resolve_device_config_schema(device: Device | None) -> dict[str, Any]:
    if device is not None and device.config_schema_json:
        try:
            loaded = json.loads(device.config_schema_json)
            if isinstance(loaded, dict):
                return loaded
        except json.JSONDecodeError:
            pass
    if device is not None:
        try:
            return _WEARABLE_REGISTRY.get(device.driver_id).config_schema()
        except Exception as exc:
            _LOG.debug("Falling back to HK13 config schema for %s: %s", device.device_mac, exc)
    return dict(HK13_CONFIG_SCHEMA)


def device_supports_alarms(device: Device | None) -> bool:
    return resolve_device_driver_id(device) == "zepp_helio_strap"


def serialize_user_profile(session: Session, user: User) -> UserProfileSummary:
    active_devices = session.execute(
        select(DeviceAssignment, Device)
        .join(Device, Device.device_mac == DeviceAssignment.device_mac)
        .where(
            DeviceAssignment.user_id == user.user_id,
            DeviceAssignment.is_active == 1,
            Device.is_archived == 0,
        )
        .order_by(DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc())
    ).all()
    device_count = len(active_devices)
    primary_watch_name: str | None = None
    if active_devices:
        first_assign, first_dev = active_devices[0]
        primary_watch_name = first_assign.label or first_dev.name or first_dev.device_mac

    last_sync_utc = session.scalar(
        select(func.max(SyncRun.finished_utc)).where(
            SyncRun.user_id == user.user_id,
            SyncRun.finished_utc.is_not(None),
        )
    )
    avatar_url = (
        f"/api/v1/users/{user.user_id}/avatar?v={user.avatar_updated_utc or user.updated_utc}"
        if user.avatar_path
        else None
    )
    w_unit, h_unit, t_unit = resolve_profile_units(
        user.unit_system, user.weight_unit, user.height_unit, user.tape_unit
    )
    return UserProfileSummary(
        user_id=user.user_id,
        slug=user.slug,
        display_name=user.display_name,
        timezone=user.timezone,
        unit_system=user.unit_system,  # type: ignore[arg-type]
        weight_unit=w_unit,
        height_unit=h_unit,
        tape_unit=t_unit,
        merge_strategy=user.merge_strategy,  # type: ignore[arg-type]
        birth_year=user.birth_year,
        birth_date=user.birth_date,
        sex=user.sex,
        height_cm=user.height_cm,
        avatar_url=avatar_url,
        avatar_updated_utc=user.avatar_updated_utc,
        is_default=bool(user.is_default),
        device_count=device_count,
        primary_watch_name=primary_watch_name,
        last_sync_utc=int(last_sync_utc) if last_sync_utc is not None else None,
        created_utc=user.created_utc,
        updated_utc=user.updated_utc,
    )


def list_user_assigned_devices(
    session: Session,
    user_id: int,
    *,
    secret_store: DeviceSecretStore | None = None,
) -> list[AssignedDeviceSummary]:
    """Return all actively assigned watches for user_id with latest battery & sync status."""
    assignments = session.scalars(
        select(DeviceAssignment)
        .where(DeviceAssignment.user_id == user_id, DeviceAssignment.is_active == 1)
        .order_by(DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc())
    ).all()

    out: list[AssignedDeviceSummary] = []
    for a in assignments:
        dev = session.get(Device, a.device_mac)
        driver_id = resolve_device_driver_id(dev)
        has_auth_key = False
        if secret_store is not None and driver_id == DRIVER_ID_ZEPP_HELIO_STRAP:
            has_auth_key = secret_store.has_key(a.device_mac, prefix=ZEPP_SECRET_PREFIX)
        last_bat = session.execute(
            select(BatteryReading)
            .where(BatteryReading.device_mac == a.device_mac)
            .order_by(desc(BatteryReading.recorded_ts_utc))
            .limit(1)
        ).scalar_one_or_none()
        last_run = session.execute(
            select(SyncRun)
            .where(SyncRun.device_mac == a.device_mac)
            .order_by(desc(SyncRun.run_id))
            .limit(1)
        ).scalar_one_or_none()

        roles: list[str] = []
        if a.preferred_roles_json:
            try:
                parsed = json.loads(a.preferred_roles_json)
                if isinstance(parsed, list):
                    roles = [str(x) for x in parsed]
            except json.JSONDecodeError:
                pass

        out.append(
            AssignedDeviceSummary(
                assignment_id=a.assignment_id,
                device_mac=a.device_mac,
                user_id=a.user_id,
                name=dev.name if dev else None,
                label=a.label,
                driver_id=driver_id,
                sync_interval_minutes=dev.sync_interval_minutes if dev else None,
                config_schema=resolve_device_config_schema(dev) if dev else None,
                supports_alarms=device_supports_alarms(dev),
                has_auth_key=has_auth_key,
                priority=a.priority,
                preferred_roles=roles,
                is_active=bool(a.is_active),
                assigned_at_utc=a.assigned_at_utc,
                firmware_rev=dev.firmware_rev if dev else None,
                hardware_rev=dev.hardware_rev if dev else None,
                last_seen_utc=dev.last_seen_utc if dev else None,
                latest_battery=(
                    BatterySnapshot(
                        level_pct=last_bat.level_pct,
                        is_charging=bool(last_bat.is_charging),
                        recorded_ts_utc=last_bat.recorded_ts_utc,
                        source=last_bat.source,
                    )
                    if last_bat
                    else None
                ),
                last_sync_utc=(last_run.finished_utc or last_run.started_utc) if last_run else None,
                last_sync_status=last_run.status if last_run else None,
            )
        )
    return out


def get_primary_device(
    session: Session,
    *,
    user_id: int | None = None,
    device_mac: str | None = None,
) -> Device | None:
    """Resolve target watch: explicit device_mac, else highest-priority active watch for user."""
    if device_mac:
        return session.get(Device, normalize_mac(device_mac))
    if user_id is not None:
        assignment = session.scalar(
            select(DeviceAssignment)
            .where(DeviceAssignment.user_id == user_id, DeviceAssignment.is_active == 1)
            .order_by(DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc())
            .limit(1)
        )
        if assignment is None:
            return None
        return session.get(Device, assignment.device_mac)
    return session.execute(
        select(Device).where(Device.is_archived == 0).order_by(desc(Device.last_seen_utc)).limit(1)
    ).scalar_one_or_none()


def query_meta(
    session: Session,
    sync_version: str,
    user_ref: int | str | None = None,
) -> MetaResponse:
    users_count = int(session.scalar(select(func.count()).select_from(User)) or 0)
    user = resolve_user_in_session(session, user_ref)
    if user is None:
        return MetaResponse(users_count=users_count, sync_version=sync_version)

    uid = user.user_id
    active_user_summary = serialize_user_profile(session, user)
    assigned_devices = list_user_assigned_devices(session, uid)
    primary_assigned = assigned_devices[0] if assigned_devices else None
    primary_dev = (
        session.get(Device, primary_assigned.device_mac) if primary_assigned is not None else None
    )

    bounds_row = session.execute(
        text("""
            SELECT MIN(d) AS min_d, MAX(d) AS max_d, COUNT(DISTINCT d) AS total_d
            FROM (
                SELECT local_date AS d FROM heart_rate_5m WHERE user_id = :uid
                UNION
                SELECT local_date AS d FROM activity_15m WHERE user_id = :uid
                UNION
                SELECT local_date AS d FROM daily_activity_summary WHERE user_id = :uid
                UNION
                SELECT local_date AS d FROM sleep_sessions WHERE user_id = :uid
                UNION
                SELECT local_date AS d FROM energy_scores_5m WHERE user_id = :uid
            )
            """),
        {"uid": uid},
    ).first()

    complete_row = session.execute(
        text("""
            SELECT COUNT(*) FROM (
                SELECT local_date
                FROM (
                    SELECT DISTINCT local_date, slot_index
                    FROM heart_rate_5m
                    WHERE user_id = :uid
                )
                GROUP BY local_date
                HAVING COUNT(*) >= 144
            )
            """),
        {"uid": uid},
    ).first()

    last_run = session.execute(
        select(SyncRun).where(SyncRun.user_id == uid).order_by(desc(SyncRun.run_id)).limit(1)
    ).scalar_one_or_none()

    latest_battery = primary_assigned.latest_battery if primary_assigned else None

    return MetaResponse(
        users_count=users_count,
        active_user=active_user_summary,
        device=(
            DeviceSummary(
                device_mac=primary_dev.device_mac,
                name=primary_dev.name,
                driver_id=resolve_device_driver_id(primary_dev),
                sync_interval_minutes=primary_dev.sync_interval_minutes,
                firmware_rev=primary_dev.firmware_rev,
                hardware_rev=primary_dev.hardware_rev,
                last_seen_utc=primary_dev.last_seen_utc,
            )
            if primary_dev
            else None
        ),
        devices=assigned_devices,
        earliest_date=str(bounds_row[0]) if bounds_row and bounds_row[0] else None,
        latest_date=str(bounds_row[1]) if bounds_row and bounds_row[1] else None,
        total_days=int(bounds_row[2]) if bounds_row and bounds_row[2] else 0,
        complete_days=int(complete_row[0]) if complete_row and complete_row[0] else 0,
        sync_version=sync_version,
        last_sync_utc=(last_run.finished_utc or last_run.started_utc) if last_run else None,
        last_sync_status=last_run.status if last_run else None,
        latest_battery=latest_battery,
    )


def query_device_status(
    session: Session,
    days: int = 30,
    *,
    user_id: int | None = None,
    device_mac: str | None = None,
) -> DeviceStatusResponse:
    device = get_primary_device(session, user_id=user_id, device_mac=device_mac)
    if device is None:
        return DeviceStatusResponse()

    mac = device.device_mac
    cutoff_utc = int((dt.datetime.now(dt.UTC) - dt.timedelta(days=max(1, days))).timestamp())

    configs = (
        session.execute(
            select(DeviceConfig)
            .where(DeviceConfig.device_mac == mac)
            .order_by(DeviceConfig.config_key)
        )
        .scalars()
        .all()
    )

    batteries = (
        session.execute(
            select(BatteryReading)
            .where(
                BatteryReading.device_mac == mac,
                BatteryReading.recorded_ts_utc >= cutoff_utc,
            )
            .order_by(BatteryReading.recorded_ts_utc)
        )
        .scalars()
        .all()
    )

    runs = (
        session.execute(
            select(SyncRun)
            .options(selectinload(SyncRun.domain_logs))
            .where(SyncRun.device_mac == mac)
            .order_by(desc(SyncRun.run_id))
            .limit(25)
        )
        .scalars()
        .all()
    )

    alerts = (
        session.execute(
            select(DeviceAlert)
            .where(DeviceAlert.device_mac == mac)
            .order_by(desc(DeviceAlert.triggered_ts_utc))
            .limit(50)
        )
        .scalars()
        .all()
    )

    return DeviceStatusResponse(
        device=DeviceSummary(
            device_mac=device.device_mac,
            name=device.name,
            driver_id=resolve_device_driver_id(device),
            sync_interval_minutes=device.sync_interval_minutes,
            firmware_rev=device.firmware_rev,
            hardware_rev=device.hardware_rev,
            last_seen_utc=device.last_seen_utc,
        ),
        configs=[
            DeviceConfigItem(
                config_key=c.config_key,
                config_json=c.config_json,
                updated_utc=c.updated_utc,
            )
            for c in configs
        ],
        battery_history=[
            BatterySnapshot(
                level_pct=b.level_pct,
                is_charging=bool(b.is_charging),
                recorded_ts_utc=b.recorded_ts_utc,
                source=b.source,
            )
            for b in batteries
        ],
        sync_runs=[
            SyncRunItem(
                run_id=r.run_id,
                started_utc=r.started_utc,
                finished_utc=r.finished_utc,
                status=r.status,
                lookback_days=r.lookback_days,
                error_message=r.error_message,
                domains=[
                    SyncDomainLogItem(
                        domain=d.domain,
                        fetched_raw=d.fetched_raw,
                        valid_records=d.valid_records,
                        skipped_invalid=d.skipped_invalid,
                        inserted=d.inserted,
                        updated=d.updated,
                        unchanged=d.unchanged,
                        status=d.status,
                        error_message=d.error_message,
                    )
                    for d in sorted(r.domain_logs, key=lambda x: x.domain)
                ],
            )
            for r in runs
        ],
        alerts=[
            AlertData(
                alert_type=a.alert_type,
                triggered_ts_utc=a.triggered_ts_utc,
                value=a.value,
                message=a.message,
            )
            for a in alerts
        ],
    )


def _parse_config_dict(raw_json: str | None) -> dict[str, Any] | None:
    if not raw_json:
        return None
    try:
        loaded = json.loads(raw_json)
        return loaded if isinstance(loaded, dict) else None
    except json.JSONDecodeError:
        return None


def _compute_config_status(
    config_key: str,
    desired_dict: dict[str, Any] | None,
    actual_dict: dict[str, Any] | None,
    desired_updated_utc: int | None,
    applied_utc: int | None,
) -> ConfigSyncState:
    if desired_dict is None:
        return "unconfigured"
    if actual_dict is None:
        return "pending"
    if sensor_configs_match(config_key, desired_dict, actual_dict):
        return "synced"
    if (
        applied_utc is not None
        and desired_updated_utc is not None
        and applied_utc >= desired_updated_utc
    ):
        return "drift"
    return "pending"


def _parse_hr_values(raw: dict[str, Any] | None) -> HRConfigValues | None:
    if raw is None:
        return None
    interval = int(raw.get("interval_min", 10))
    if interval not in (5, 10, 15, 20, 30, 60):
        interval = 10
    return HRConfigValues(
        enabled=bool(raw.get("enabled", False)),
        interval_min=interval,  # type: ignore[arg-type]
        low_hr_threshold=int(raw.get("low_hr_threshold", 0)),
        high_hr_threshold=int(raw.get("high_hr_threshold", 0)),
        warning_switch=int(raw.get("warning_switch", 0)),
    )


def _parse_simple_values(raw: dict[str, Any] | None) -> SimpleSensorConfigValues | None:
    if raw is None:
        return None
    raw_interval = raw.get("interval_min")
    return SimpleSensorConfigValues(
        enabled=bool(raw.get("enabled", False)),
        interval_min=int(raw_interval) if isinstance(raw_interval, int) else None,
    )


def query_watch_config(
    session: Session,
    *,
    user_id: int | None = None,
    device_mac: str | None = None,
) -> WatchConfigResponse:
    """Return desired vs. actual sensor configs and sync status for a watch."""
    device = get_primary_device(session, user_id=user_id, device_mac=device_mac)
    if device is None:
        return WatchConfigResponse()

    mac = device.device_mac
    actual_rows = {
        r.config_key: r
        for r in session.execute(
            select(DeviceConfig).where(DeviceConfig.device_mac == mac)
        ).scalars()
    }
    desired_rows = {
        r.config_key: r
        for r in session.execute(
            select(DesiredDeviceConfig).where(
                DesiredDeviceConfig.device_mac == mac,
                DesiredDeviceConfig.deleted_utc.is_(None),
            )
        ).scalars()
    }

    hr_act_row = actual_rows.get(CONFIG_KEY_HR)
    hr_des_row = desired_rows.get(CONFIG_KEY_HR)
    hr_act_dict = _parse_config_dict(hr_act_row.config_json if hr_act_row else None)
    hr_des_dict = _parse_config_dict(hr_des_row.config_json if hr_des_row else None)
    hr_entry = HRConfigEntry(
        config_key="hr_continuous",
        status=_compute_config_status(
            CONFIG_KEY_HR,
            hr_des_dict,
            hr_act_dict,
            hr_des_row.updated_utc if hr_des_row else None,
            hr_des_row.applied_utc if hr_des_row else None,
        ),
        desired=_parse_hr_values(hr_des_dict),
        actual=_parse_hr_values(hr_act_dict),
        desired_updated_utc=hr_des_row.updated_utc if hr_des_row else None,
        actual_updated_utc=hr_act_row.updated_utc if hr_act_row else None,
        applied_utc=hr_des_row.applied_utc if hr_des_row else None,
    )

    def _build_simple(
        key: Literal["spo2_timed", "stress_continuous", "hrv_continuous"],
    ) -> SimpleSensorConfigEntry:
        act_row = actual_rows.get(key)
        des_row = desired_rows.get(key)
        act_dict = _parse_config_dict(act_row.config_json if act_row else None)
        des_dict = _parse_config_dict(des_row.config_json if des_row else None)
        return SimpleSensorConfigEntry(
            config_key=key,
            status=_compute_config_status(
                key,
                des_dict,
                act_dict,
                des_row.updated_utc if des_row else None,
                des_row.applied_utc if des_row else None,
            ),
            desired=_parse_simple_values(des_dict),
            actual=_parse_simple_values(act_dict),
            desired_updated_utc=des_row.updated_utc if des_row else None,
            actual_updated_utc=act_row.updated_utc if act_row else None,
            applied_utc=des_row.applied_utc if des_row else None,
        )

    spo2_entry = _build_simple(CONFIG_KEY_SPO2)  # type: ignore[arg-type]
    stress_entry = _build_simple(CONFIG_KEY_STRESS)  # type: ignore[arg-type]
    hrv_entry = _build_simple(CONFIG_KEY_HRV)  # type: ignore[arg-type]

    driver_id = resolve_device_driver_id(device)
    config_schema = resolve_device_config_schema(device)
    supports_alarms = device_supports_alarms(device)

    dynamic_fields: dict[str, DynamicConfigFieldEntry] = {}
    schema_fields = config_schema.get("fields", []) if isinstance(config_schema, dict) else []
    for fdef in schema_fields:
        if not isinstance(fdef, dict):
            continue
        fkey = str(fdef.get("key") or "")
        if not fkey:
            continue
        act_row = actual_rows.get(fkey)
        des_row = desired_rows.get(fkey)
        act_dict = _parse_config_dict(act_row.config_json if act_row else None)
        des_dict = _parse_config_dict(des_row.config_json if des_row else None)
        act_val = act_dict.get("value", act_dict.get("enabled")) if act_dict is not None else None
        des_val = des_dict.get("value", des_dict.get("enabled")) if des_dict is not None else None
        if des_val is None:
            f_status: ConfigSyncState = "unconfigured"
        elif act_val is None:
            f_status = "pending"
        elif act_val == des_val:
            f_status = "synced"
        elif (
            des_row is not None
            and des_row.applied_utc is not None
            and des_row.applied_utc >= des_row.updated_utc
        ):
            f_status = "drift"
        else:
            f_status = "pending"
        dynamic_fields[fkey] = DynamicConfigFieldEntry(
            config_key=fkey,
            status=f_status,
            desired=des_val,
            actual=act_val,
            desired_updated_utc=des_row.updated_utc if des_row else None,
            actual_updated_utc=act_row.updated_utc if act_row else None,
            applied_utc=des_row.applied_utc if des_row else None,
        )

    if driver_id == "zepp_helio_strap" and dynamic_fields:
        statuses = [entry.status for entry in dynamic_fields.values()]
    else:
        statuses = [hr_entry.status, spo2_entry.status, stress_entry.status, hrv_entry.status]
    pending_count = sum(1 for s in statuses if s == "pending")
    drift_count = sum(1 for s in statuses if s == "drift")

    if drift_count > 0:
        overall: ConfigSyncState = "drift"
    elif pending_count > 0:
        overall = "pending"
    elif any(s == "synced" for s in statuses):
        overall = "synced"
    else:
        overall = "unconfigured"

    return WatchConfigResponse(
        device_mac=mac,
        device_name=device.name,
        driver_id=driver_id,
        sync_interval_minutes=device.sync_interval_minutes,
        config_schema=config_schema,
        supports_alarms=supports_alarms,
        overall_status=overall,
        pending_count=pending_count,
        drift_count=drift_count,
        hr_continuous=hr_entry,
        spo2_timed=spo2_entry,
        stress_continuous=stress_entry,
        hrv_continuous=hrv_entry,
        fields=dynamic_fields,
    )


def list_device_alarms(session: Session, device_mac: str) -> list[DeviceAlarmItem]:
    """Return active on-device vibration alarms with desired-vs-actual status."""
    mac = normalize_mac(device_mac)
    rows = list(
        session.scalars(
            select(DeviceAlarm)
            .where(DeviceAlarm.device_mac == mac, DeviceAlarm.deleted_utc.is_(None))
            .order_by(DeviceAlarm.alarm_slot.asc())
        ).all()
    )
    items: list[DeviceAlarmItem] = []
    for row in rows:
        desired = _parse_config_dict(row.desired_state_json)
        if desired is None:
            status: ConfigSyncState = "synced" if row.applied_utc else "unconfigured"
            eff_hour = row.hour
            eff_min = row.minute
            eff_repeat = row.repeat_mask
            eff_enabled = bool(row.enabled)
            eff_snooze = bool(row.snooze)
            eff_title = row.title
        else:
            eff_hour = int(desired.get("hour", row.hour))
            eff_min = int(desired.get("minute", row.minute))
            eff_repeat = int(desired.get("repeat_mask", row.repeat_mask))
            eff_enabled = bool(desired.get("enabled", bool(row.enabled)))
            eff_snooze = bool(desired.get("snooze", bool(row.snooze)))
            eff_title = str(desired.get("title", row.title))
            matches = (
                eff_hour == row.hour
                and eff_min == row.minute
                and eff_repeat == row.repeat_mask
                and eff_enabled == bool(row.enabled)
                and eff_snooze == bool(row.snooze)
                and eff_title == row.title
            )
            status = "synced" if matches and row.applied_utc is not None else "pending"
        items.append(
            DeviceAlarmItem(
                device_mac=row.device_mac,
                alarm_slot=row.alarm_slot,
                hour=eff_hour,
                minute=eff_min,
                repeat_mask=eff_repeat,
                enabled=eff_enabled,
                snooze=eff_snooze,
                title=eff_title,
                status=status,
                applied_utc=row.applied_utc,
                updated_utc=row.updated_utc,
            )
        )
    return items

"""Device metadata, battery history, sync audit logs, and alert queries."""

from __future__ import annotations

import datetime as dt

from sqlalchemy import desc, func, select, text
from sqlalchemy.orm import Session, selectinload

from core.queries.schemas import (
    AlertData,
    BatterySnapshot,
    DeviceConfigItem,
    DeviceStatusResponse,
    DeviceSummary,
    MetaResponse,
    SyncDomainLogItem,
    SyncRunItem,
)
from core.db.models import (
    BatteryReading,
    Device,
    DeviceAlert,
    DeviceConfig,
    SyncRun,
)


def get_primary_device(session: Session) -> Device | None:
    return session.execute(
        select(Device).order_by(desc(Device.last_seen_utc)).limit(1)
    ).scalar_one_or_none()


def query_meta(session: Session, sync_version: str) -> MetaResponse:
    device = get_primary_device(session)
    if device is None:
        return MetaResponse(sync_version=sync_version)

    mac = device.device_mac
    # Fast date bounds across primary time-series tables
    bounds_row = session.execute(
        text("""
            SELECT MIN(d) AS min_d, MAX(d) AS max_d, COUNT(DISTINCT d) AS total_d
            FROM (
                SELECT local_date AS d FROM heart_rate_5m WHERE device_mac = :mac
                UNION
                SELECT local_date AS d FROM activity_15m WHERE device_mac = :mac
                UNION
                SELECT local_date AS d FROM daily_activity_summary WHERE device_mac = :mac
                UNION
                SELECT local_date AS d FROM sleep_sessions WHERE device_mac = :mac
                UNION
                SELECT local_date AS d FROM energy_scores_5m WHERE device_mac = :mac
            )
            """),
        {"mac": mac},
    ).first()

    complete_row = session.execute(
        text("""
            SELECT COUNT(*) FROM (
                SELECT local_date
                FROM heart_rate_5m
                WHERE device_mac = :mac
                GROUP BY local_date
                HAVING COUNT(*) >= 144
            )
            """),
        {"mac": mac},
    ).first()

    last_run = session.execute(
        select(SyncRun).where(SyncRun.device_mac == mac).order_by(desc(SyncRun.run_id)).limit(1)
    ).scalar_one_or_none()

    last_bat = session.execute(
        select(BatteryReading)
        .where(BatteryReading.device_mac == mac)
        .order_by(desc(BatteryReading.recorded_ts_utc))
        .limit(1)
    ).scalar_one_or_none()

    return MetaResponse(
        device=DeviceSummary(
            device_mac=device.device_mac,
            name=device.name,
            firmware_rev=device.firmware_rev,
            hardware_rev=device.hardware_rev,
            last_seen_utc=device.last_seen_utc,
        ),
        earliest_date=str(bounds_row[0]) if bounds_row and bounds_row[0] else None,
        latest_date=str(bounds_row[1]) if bounds_row and bounds_row[1] else None,
        total_days=int(bounds_row[2]) if bounds_row and bounds_row[2] else 0,
        complete_days=int(complete_row[0]) if complete_row and complete_row[0] else 0,
        sync_version=sync_version,
        last_sync_utc=(last_run.finished_utc or last_run.started_utc) if last_run else None,
        last_sync_status=last_run.status if last_run else None,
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
    )


def query_device_status(session: Session, days: int = 30) -> DeviceStatusResponse:
    device = get_primary_device(session)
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

    _ = func  # keep import clean if needed
    return DeviceStatusResponse(
        device=DeviceSummary(
            device_mac=device.device_mac,
            name=device.name,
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

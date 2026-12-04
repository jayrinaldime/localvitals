"""Read-only queries and analytics for dated body weight and height logs."""

from __future__ import annotations

import datetime as dt
from typing import cast

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.db.models import BodyHeightLog, BodyWeightLog, User
from core.queries.schemas import (
    BmiCategory,
    BodyHeightLogEntry,
    BodyHeightSource,
    BodyMetricsSummaryResponse,
    BodyWeightLogEntry,
    BodyWeightSource,
    HeightTrendPoint,
    UnitSystem,
    WeightTrendPoint,
)


def compute_bmi(weight_kg: float | None, height_cm: float | None) -> float | None:
    """Return BMI (kg/m^2) rounded to 1 decimal place, or None if inputs are invalid."""
    if weight_kg is None or height_cm is None or weight_kg <= 0 or height_cm <= 0:
        return None
    height_m = height_cm / 100.0
    return round(weight_kg / (height_m * height_m), 1)


def classify_bmi(bmi: float | None) -> BmiCategory | None:
    """Classify BMI using standard WHO adult thresholds."""
    if bmi is None:
        return None
    if bmi < 18.5:
        return "underweight"
    if bmi < 25.0:
        return "normal"
    if bmi < 30.0:
        return "overweight"
    return "obese"


def serialize_weight_log(row: BodyWeightLog) -> BodyWeightLogEntry:
    return BodyWeightLogEntry(
        log_id=row.log_id,
        user_id=row.user_id,
        local_date=row.local_date,
        measured_ts_utc=row.measured_ts_utc,
        weight_kg=row.weight_kg,
        body_fat_pct=row.body_fat_pct,
        source=cast(BodyWeightSource, row.source),
        notes=row.notes,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def serialize_height_log(row: BodyHeightLog) -> BodyHeightLogEntry:
    return BodyHeightLogEntry(
        log_id=row.log_id,
        user_id=row.user_id,
        local_date=row.local_date,
        measured_ts_utc=row.measured_ts_utc,
        height_cm=row.height_cm,
        source=cast(BodyHeightSource, row.source),
        notes=row.notes,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def query_body_weight_logs(
    session: Session,
    user_id: int,
    *,
    from_date: str | None = None,
    to_date: str | None = None,
    limit: int = 365,
) -> tuple[list[BodyWeightLogEntry], int]:
    stmt = select(BodyWeightLog).where(
        BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None)
    )
    count_stmt = select(func.count(BodyWeightLog.log_id)).where(
        BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None)
    )
    if from_date:
        stmt = stmt.where(BodyWeightLog.local_date >= from_date)
        count_stmt = count_stmt.where(BodyWeightLog.local_date >= from_date)
    if to_date:
        stmt = stmt.where(BodyWeightLog.local_date <= to_date)
        count_stmt = count_stmt.where(BodyWeightLog.local_date <= to_date)
    total = int(session.execute(count_stmt).scalar() or 0)
    rows = (
        session.execute(
            stmt.order_by(
                BodyWeightLog.local_date.desc(),
                BodyWeightLog.measured_ts_utc.desc(),
                BodyWeightLog.log_id.desc(),
            ).limit(limit)
        )
        .scalars()
        .all()
    )
    return [serialize_weight_log(r) for r in rows], total


def query_body_height_logs(
    session: Session,
    user_id: int,
    *,
    from_date: str | None = None,
    to_date: str | None = None,
    limit: int = 365,
) -> tuple[list[BodyHeightLogEntry], int]:
    stmt = select(BodyHeightLog).where(
        BodyHeightLog.user_id == user_id, BodyHeightLog.deleted_utc.is_(None)
    )
    count_stmt = select(func.count(BodyHeightLog.log_id)).where(
        BodyHeightLog.user_id == user_id, BodyHeightLog.deleted_utc.is_(None)
    )
    if from_date:
        stmt = stmt.where(BodyHeightLog.local_date >= from_date)
        count_stmt = count_stmt.where(BodyHeightLog.local_date >= from_date)
    if to_date:
        stmt = stmt.where(BodyHeightLog.local_date <= to_date)
        count_stmt = count_stmt.where(BodyHeightLog.local_date <= to_date)
    total = int(session.execute(count_stmt).scalar() or 0)
    rows = (
        session.execute(
            stmt.order_by(
                BodyHeightLog.local_date.desc(),
                BodyHeightLog.measured_ts_utc.desc(),
                BodyHeightLog.log_id.desc(),
            ).limit(limit)
        )
        .scalars()
        .all()
    )
    return [serialize_height_log(r) for r in rows], total


def _build_weight_trend(entries_desc: list[BodyWeightLogEntry]) -> list[WeightTrendPoint]:
    """Collapse same-day readings (latest per day) in ascending order with 7-day rolling average."""
    by_date: dict[str, BodyWeightLogEntry] = {}
    for entry in entries_desc:
        if entry.local_date not in by_date:
            by_date[entry.local_date] = entry

    ordered = [by_date[d] for d in sorted(by_date.keys())]
    parsed_dates = [dt.date.fromisoformat(e.local_date) for e in ordered]
    trend: list[WeightTrendPoint] = []
    for idx, entry in enumerate(ordered):
        cur_date = parsed_dates[idx]
        cutoff = cur_date - dt.timedelta(days=6)
        window_vals = [
            ordered[j].weight_kg for j in range(idx + 1) if cutoff <= parsed_dates[j] <= cur_date
        ]
        avg_7d = round(sum(window_vals) / len(window_vals), 2) if window_vals else None
        trend.append(
            WeightTrendPoint(
                local_date=entry.local_date,
                weight_kg=entry.weight_kg,
                rolling_7d_avg_kg=avg_7d,
                body_fat_pct=entry.body_fat_pct,
            )
        )
    return trend


def _build_height_trend(entries_desc: list[BodyHeightLogEntry]) -> list[HeightTrendPoint]:
    """Collapse same-day height readings (latest per day) in ascending date order."""
    by_date: dict[str, BodyHeightLogEntry] = {}
    for entry in entries_desc:
        if entry.local_date not in by_date:
            by_date[entry.local_date] = entry
    return [
        HeightTrendPoint(local_date=d, height_cm=by_date[d].height_cm)
        for d in sorted(by_date.keys())
    ]


def query_body_metrics_summary(
    session: Session,
    user_id: int,
    *,
    from_date: str | None = None,
    to_date: str | None = None,
    limit: int = 365,
) -> BodyMetricsSummaryResponse:
    """Compute latest weight/height, BMI, deltas, rolling trend, and history for a user."""
    user = session.get(User, user_id)
    unit_system: UnitSystem = (
        cast(UnitSystem, user.unit_system)
        if user and user.unit_system in ("metric", "imperial")
        else "metric"
    )
    profile_height_cm = user.height_cm if user is not None else None

    weight_logs, weight_count = query_body_weight_logs(
        session, user_id, from_date=from_date, to_date=to_date, limit=limit
    )
    height_logs, height_count = query_body_height_logs(
        session, user_id, from_date=from_date, to_date=to_date, limit=limit
    )

    # Always resolve true latest overall weight & height for KPIs / BMI
    latest_weight_row = session.execute(
        select(BodyWeightLog)
        .where(BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None))
        .order_by(
            BodyWeightLog.local_date.desc(),
            BodyWeightLog.measured_ts_utc.desc(),
            BodyWeightLog.log_id.desc(),
        )
        .limit(1)
    ).scalar_one_or_none()
    latest_height_row = session.execute(
        select(BodyHeightLog)
        .where(BodyHeightLog.user_id == user_id, BodyHeightLog.deleted_utc.is_(None))
        .order_by(
            BodyHeightLog.local_date.desc(),
            BodyHeightLog.measured_ts_utc.desc(),
            BodyHeightLog.log_id.desc(),
        )
        .limit(1)
    ).scalar_one_or_none()

    latest_weight = serialize_weight_log(latest_weight_row) if latest_weight_row else None
    latest_height = serialize_height_log(latest_height_row) if latest_height_row else None
    effective_height_cm = (
        latest_height.height_cm if latest_height is not None else profile_height_cm
    )

    bmi = compute_bmi(
        latest_weight.weight_kg if latest_weight is not None else None,
        effective_height_cm,
    )
    bmi_category = classify_bmi(bmi)

    # 30-day weight delta: latest weight vs closest reading on or before (latest_date - 30d),
    # or earliest reading within the last 30 days if none older exists.
    weight_delta_30d_kg: float | None = None
    if latest_weight is not None:
        cutoff_30d = (
            dt.date.fromisoformat(latest_weight.local_date) - dt.timedelta(days=30)
        ).isoformat()
        ref_row = session.execute(
            select(BodyWeightLog)
            .where(
                BodyWeightLog.user_id == user_id,
                BodyWeightLog.deleted_utc.is_(None),
                BodyWeightLog.local_date <= cutoff_30d,
            )
            .order_by(
                BodyWeightLog.local_date.desc(),
                BodyWeightLog.measured_ts_utc.desc(),
                BodyWeightLog.log_id.desc(),
            )
            .limit(1)
        ).scalar_one_or_none()
        if ref_row is None:
            ref_row = session.execute(
                select(BodyWeightLog)
                .where(
                    BodyWeightLog.user_id == user_id,
                    BodyWeightLog.deleted_utc.is_(None),
                    BodyWeightLog.log_id != latest_weight.log_id,
                )
                .order_by(
                    BodyWeightLog.local_date.asc(),
                    BodyWeightLog.measured_ts_utc.asc(),
                    BodyWeightLog.log_id.asc(),
                )
                .limit(1)
            ).scalar_one_or_none()
        if ref_row is not None:
            weight_delta_30d_kg = round(latest_weight.weight_kg - ref_row.weight_kg, 2)

    # Total height delta (latest - earliest logged height)
    height_delta_total_cm: float | None = None
    if latest_height is not None:
        earliest_height_row = session.execute(
            select(BodyHeightLog)
            .where(
                BodyHeightLog.user_id == user_id,
                BodyHeightLog.deleted_utc.is_(None),
                BodyHeightLog.log_id != latest_height.log_id,
            )
            .order_by(
                BodyHeightLog.local_date.asc(),
                BodyHeightLog.measured_ts_utc.asc(),
                BodyHeightLog.log_id.asc(),
            )
            .limit(1)
        ).scalar_one_or_none()
        if earliest_height_row is not None:
            height_delta_total_cm = round(
                latest_height.height_cm - earliest_height_row.height_cm, 2
            )

    return BodyMetricsSummaryResponse(
        user_id=user_id,
        unit_system=unit_system,
        latest_weight=latest_weight,
        latest_height=latest_height,
        profile_height_cm=effective_height_cm,
        bmi=bmi,
        bmi_category=bmi_category,
        weight_delta_30d_kg=weight_delta_30d_kg,
        height_delta_total_cm=height_delta_total_cm,
        weight_count=weight_count,
        height_count=height_count,
        weight_trend=_build_weight_trend(weight_logs),
        height_trend=_build_height_trend(height_logs),
        weight_logs=weight_logs,
        height_logs=height_logs,
    )

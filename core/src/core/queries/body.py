"""Read-only queries and analytics for dated body weight and height logs."""

from __future__ import annotations

import datetime as dt
import statistics
from typing import cast

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.db.models import BodyCompositionDetail, BodyHeightLog, BodyWeightLog, User
from core.queries.schemas import (
    BmiCategory,
    BodyCompositionDetailsDto,
    BodyHeightLogEntry,
    BodyHeightSource,
    BodyMetricsSummaryResponse,
    BodyPeriodDeltasDto,
    BodyWeightLogEntry,
    BodyWeightSource,
    BodyWeightStatsDto,
    DerivedBodyMetricsDto,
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


def compute_derived_body_metrics(
    weight_kg: float,
    body_fat_pct: float | None,
    detail: BodyCompositionDetail | None,
    height_cm: float | None,
) -> DerivedBodyMetricsDto | None:
    """Compute the 9 derived body composition metrics for a ble_scale record."""
    if detail is None:
        return None
    fat_mass_kg = round(weight_kg * (body_fat_pct / 100.0), 2) if body_fat_pct is not None else None
    lean_mass_kg = round(weight_kg - fat_mass_kg, 2) if fat_mass_kg is not None else None
    skeletal_muscle_mass_kg = (
        round(weight_kg * (detail.skeletal_muscle_pct / 100.0), 2)
        if detail.skeletal_muscle_pct is not None
        else None
    )
    subcutaneous_fat_mass_kg = (
        round(weight_kg * (detail.subcutaneous_fat_pct / 100.0), 2)
        if detail.subcutaneous_fat_pct is not None
        else None
    )
    internal_fat_pct = (
        round(body_fat_pct - detail.subcutaneous_fat_pct, 2)
        if body_fat_pct is not None and detail.subcutaneous_fat_pct is not None
        else None
    )
    internal_fat_mass_kg = (
        round(fat_mass_kg - subcutaneous_fat_mass_kg, 2)
        if fat_mass_kg is not None and subcutaneous_fat_mass_kg is not None
        else None
    )
    height_m = height_cm / 100.0 if height_cm and height_cm > 0 else None
    ffmi = (
        round(lean_mass_kg / (height_m * height_m), 2)
        if lean_mass_kg is not None and height_m is not None
        else None
    )
    fmi = (
        round(fat_mass_kg / (height_m * height_m), 2)
        if fat_mass_kg is not None and height_m is not None
        else None
    )
    muscle_to_fat_ratio = (
        round(skeletal_muscle_mass_kg / fat_mass_kg, 2)
        if skeletal_muscle_mass_kg is not None and fat_mass_kg is not None and fat_mass_kg > 0
        else None
    )
    return DerivedBodyMetricsDto(
        fat_mass_kg=fat_mass_kg,
        lean_mass_kg=lean_mass_kg,
        skeletal_muscle_mass_kg=skeletal_muscle_mass_kg,
        subcutaneous_fat_mass_kg=subcutaneous_fat_mass_kg,
        internal_fat_mass_kg=internal_fat_mass_kg,
        internal_fat_pct=internal_fat_pct,
        ffmi=ffmi,
        fmi=fmi,
        muscle_to_fat_ratio=muscle_to_fat_ratio,
    )


def serialize_weight_log(
    row: BodyWeightLog,
    *,
    detail: BodyCompositionDetail | None = None,
    height_cm: float | None = None,
) -> BodyWeightLogEntry:
    composition: BodyCompositionDetailsDto | None = None
    derived: DerivedBodyMetricsDto | None = None
    if row.source == "ble_scale" and detail is not None:
        composition = BodyCompositionDetailsDto(
            skeletal_muscle_pct=detail.skeletal_muscle_pct,
            visceral_fat_level=detail.visceral_fat_level,
            bmr_kcal=detail.bmr_kcal,
            body_age_years=detail.body_age_years,
            subcutaneous_fat_pct=detail.subcutaneous_fat_pct,
            skeletal_muscle_arms_pct=detail.skeletal_muscle_arms_pct,
            skeletal_muscle_trunk_pct=detail.skeletal_muscle_trunk_pct,
            skeletal_muscle_legs_pct=detail.skeletal_muscle_legs_pct,
            subcutaneous_fat_arms_pct=detail.subcutaneous_fat_arms_pct,
            subcutaneous_fat_trunk_pct=detail.subcutaneous_fat_trunk_pct,
            subcutaneous_fat_legs_pct=detail.subcutaneous_fat_legs_pct,
        )
        derived = compute_derived_body_metrics(row.weight_kg, row.body_fat_pct, detail, height_cm)
    return BodyWeightLogEntry(
        log_id=row.log_id,
        user_id=row.user_id,
        local_date=row.local_date,
        measured_ts_utc=row.measured_ts_utc,
        weight_kg=row.weight_kg,
        bmi=row.bmi,
        body_fat_pct=row.body_fat_pct if row.source != "manual" else None,
        source=cast(BodyWeightSource, row.source),
        source_device_mac=row.source_device_mac,
        scale_slot_index=row.scale_slot_index,
        composition=composition,
        derived=derived,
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
    log_ids = [r.log_id for r in rows]
    details_by_id: dict[int, BodyCompositionDetail] = {}
    if log_ids:
        details_by_id = {
            d.log_id: d
            for d in session.scalars(
                select(BodyCompositionDetail).where(BodyCompositionDetail.log_id.in_(log_ids))
            ).all()
        }
    user = session.get(User, user_id)
    height_cm = user.height_cm if user is not None else None
    return [
        serialize_weight_log(r, detail=details_by_id.get(r.log_id), height_cm=height_cm)
        for r in rows
    ], total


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


def _resolve_range_dates(
    range_key: str,
    from_date: str | None,
    to_date: str | None,
    latest_date: str | None,
) -> tuple[str | None, str | None]:
    if from_date is not None or to_date is not None:
        return from_date, to_date
    anchor = dt.date.fromisoformat(latest_date) if latest_date else dt.date.today()
    rk = range_key.lower()
    if rk == "1d":
        return (anchor - dt.timedelta(days=1)).isoformat(), anchor.isoformat()
    if rk == "30d":
        return (anchor - dt.timedelta(days=30)).isoformat(), anchor.isoformat()
    if rk == "90d":
        return (anchor - dt.timedelta(days=90)).isoformat(), anchor.isoformat()
    if rk == "1y":
        return (anchor - dt.timedelta(days=365)).isoformat(), anchor.isoformat()
    return None, None


def _compute_weight_stats(entries: list[BodyWeightLogEntry]) -> BodyWeightStatsDto:
    if not entries:
        return BodyWeightStatsDto(count=0)
    weights = [e.weight_kg for e in entries]
    return BodyWeightStatsDto(
        min_kg=round(min(weights), 2),
        max_kg=round(max(weights), 2),
        mean_kg=round(statistics.fmean(weights), 2),
        median_kg=round(statistics.median(weights), 2),
        count=len(weights),
    )


def _opt_delta(new_val: float | None, old_val: float | None, digits: int = 2) -> float | None:
    if new_val is None or old_val is None:
        return None
    return round(new_val - old_val, digits)


def _compute_period_deltas(
    session: Session,
    user_id: int,
    range_key: str,
    window_entries_desc: list[BodyWeightLogEntry],
    latest_weight: BodyWeightLogEntry | None,
    effective_height_cm: float | None,
) -> BodyPeriodDeltasDto | None:
    if latest_weight is None:
        return None
    rk = range_key.lower()
    baseline: BodyWeightLogEntry | None = None
    if rk == "1d":
        prev_row = session.execute(
            select(BodyWeightLog)
            .where(
                BodyWeightLog.user_id == user_id,
                BodyWeightLog.deleted_utc.is_(None),
                BodyWeightLog.log_id != latest_weight.log_id,
            )
            .order_by(
                BodyWeightLog.local_date.desc(),
                BodyWeightLog.measured_ts_utc.desc(),
                BodyWeightLog.log_id.desc(),
            )
            .limit(1)
        ).scalar_one_or_none()
        if prev_row is not None:
            prev_detail = session.get(BodyCompositionDetail, prev_row.log_id)
            baseline = serialize_weight_log(
                prev_row, detail=prev_detail, height_cm=effective_height_cm
            )
        newest = latest_weight
    else:
        if len(window_entries_desc) < 2:
            return None
        newest = window_entries_desc[0]
        baseline = window_entries_desc[-1]

    if baseline is None:
        return None

    nc = newest.composition
    bc = baseline.composition
    nd = newest.derived
    bd = baseline.derived
    bmr_delta = (
        nc.bmr_kcal - bc.bmr_kcal
        if nc and bc and nc.bmr_kcal is not None and bc.bmr_kcal is not None
        else None
    )
    return BodyPeriodDeltasDto(
        start_date=baseline.local_date,
        end_date=newest.local_date,
        weight_delta_kg=_opt_delta(newest.weight_kg, baseline.weight_kg),
        bmi_delta=_opt_delta(newest.bmi, baseline.bmi, 1),
        body_fat_pct_delta=_opt_delta(newest.body_fat_pct, baseline.body_fat_pct, 1),
        skeletal_muscle_pct_delta=_opt_delta(
            nc.skeletal_muscle_pct if nc else None,
            bc.skeletal_muscle_pct if bc else None,
            1,
        ),
        visceral_fat_delta=_opt_delta(
            nc.visceral_fat_level if nc else None,
            bc.visceral_fat_level if bc else None,
            1,
        ),
        bmr_kcal_delta=bmr_delta,
        fat_mass_kg_delta=_opt_delta(
            nd.fat_mass_kg if nd else None, bd.fat_mass_kg if bd else None
        ),
        lean_mass_kg_delta=_opt_delta(
            nd.lean_mass_kg if nd else None, bd.lean_mass_kg if bd else None
        ),
    )


def query_body_metrics_summary(
    session: Session,
    user_id: int,
    *,
    range_key: str = "all",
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

    latest_height = serialize_height_log(latest_height_row) if latest_height_row else None
    effective_height_cm = (
        latest_height.height_cm if latest_height is not None else profile_height_cm
    )

    latest_detail = (
        session.get(BodyCompositionDetail, latest_weight_row.log_id)
        if latest_weight_row is not None
        else None
    )
    latest_weight = (
        serialize_weight_log(latest_weight_row, detail=latest_detail, height_cm=effective_height_cm)
        if latest_weight_row
        else None
    )

    eff_from, eff_to = _resolve_range_dates(
        range_key,
        from_date,
        to_date,
        latest_weight.local_date if latest_weight is not None else None,
    )

    weight_logs, weight_count = query_body_weight_logs(
        session, user_id, from_date=eff_from, to_date=eff_to, limit=limit
    )
    height_logs, height_count = query_body_height_logs(
        session, user_id, from_date=eff_from, to_date=eff_to, limit=limit
    )

    bmi = (
        latest_weight.bmi
        if latest_weight is not None and latest_weight.bmi is not None
        else compute_bmi(
            latest_weight.weight_kg if latest_weight is not None else None,
            effective_height_cm,
        )
    )
    bmi_category = classify_bmi(bmi)
    weight_stats = _compute_weight_stats(weight_logs)
    period_deltas = _compute_period_deltas(
        session, user_id, range_key, weight_logs, latest_weight, effective_height_cm
    )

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
        range_key=range_key,
        latest_weight=latest_weight,
        latest_height=latest_height,
        profile_height_cm=effective_height_cm,
        bmi=bmi,
        bmi_category=bmi_category,
        composition=latest_weight.composition if latest_weight else None,
        derived=latest_weight.derived if latest_weight else None,
        weight_stats=weight_stats,
        period_deltas=period_deltas,
        weight_delta_30d_kg=weight_delta_30d_kg,
        height_delta_total_cm=height_delta_total_cm,
        weight_count=weight_count,
        height_count=height_count,
        weight_trend=_build_weight_trend(weight_logs),
        height_trend=_build_height_trend(height_logs),
        weight_logs=weight_logs,
        height_logs=height_logs,
    )

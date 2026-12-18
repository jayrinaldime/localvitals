"""Read-only queries and analytics for body tape circumferences, ratios, and presets."""

from __future__ import annotations

import datetime as dt
import json
import math
from typing import cast

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.db.models import (
    BodyHeightLog,
    BodyMeasurement,
    BodyMeasurementSession,
    BodyTapeCustomPart,
    BodyTapePreset,
    User,
)
from core.queries.schemas import (
    TAPE_CUSTOM_SLOTS,
    BodyMeasurementPartDto,
    BodyMeasurementSessionEntry,
    BodyMeasurementsSummaryResponse,
    TapeBiggestImpactItem,
    TapeCustomPartEntry,
    TapeCustomSlotKey,
    TapeLimbSymmetryDto,
    TapePartLatestDto,
    TapePresetEntry,
    TapeRatiosDto,
    TapeSource,
    TapeTrendPoint,
    resolve_profile_units,
)

TAPE_DEFAULT_LABELS: dict[str, str] = {
    "neck": "Neck",
    "shoulder": "Shoulder",
    "right_arm": "R Biceps",
    "left_arm": "L Biceps",
    "chest": "Chest",
    "waist": "Waist",
    "abdomen": "Abdomen",
    "hip": "Hip",
    "right_thigh": "R Thigh",
    "left_thigh": "L Thigh",
    "right_calf": "R Calf",
    "left_calf": "L Calf",
    "custom_1": "Custom 1",
    "custom_2": "Custom 2",
    "custom_3": "Custom 3",
    "custom_4": "Custom 4",
    "custom_5": "Custom 5",
    "custom_6": "Custom 6",
}


def compute_whtr(
    waist_cm: float | None, height_cm: float | None
) -> tuple[float | None, str | None]:
    """Return (Waist-to-Height Ratio, NICE/Ashwell status) or (None, None)."""
    if waist_cm is None or height_cm is None or waist_cm <= 0 or height_cm <= 0:
        return None, None
    ratio = round(waist_cm / height_cm, 3)
    if ratio < 0.40:
        status = "underweight"
    elif ratio < 0.50:
        status = "healthy"
    elif ratio < 0.60:
        status = "increased_risk"
    else:
        status = "high_risk"
    return ratio, status


def compute_whr(waist_cm: float | None, hip_cm: float | None) -> float | None:
    """Return Waist-to-Hip Ratio rounded to 2 decimal places."""
    if waist_cm is None or hip_cm is None or waist_cm <= 0 or hip_cm <= 0:
        return None
    return round(waist_cm / hip_cm, 2)


def compute_navy_body_fat_pct(
    *,
    height_cm: float | None,
    neck_cm: float | None,
    waist_cm: float | None,
    hip_cm: float | None,
    sex: str | None,
) -> float | None:
    """Estimate body fat % using the U.S. Navy (Hodgdon & Beckett) circumference formula."""
    if (
        height_cm is None
        or neck_cm is None
        or waist_cm is None
        or height_cm <= 0
        or neck_cm <= 0
        or waist_cm <= 0
    ):
        return None
    norm_sex = (sex or "").strip().lower()
    if norm_sex == "female":
        if hip_cm is None or hip_cm <= 0:
            return None
        diff = waist_cm + hip_cm - neck_cm
        if diff <= 0:
            return None
        denom = 1.29579 - 0.35004 * math.log10(diff) + 0.22100 * math.log10(height_cm)
    else:
        diff = waist_cm - neck_cm
        if diff <= 0:
            return None
        denom = 1.0324 - 0.19077 * math.log10(diff) + 0.15456 * math.log10(height_cm)
    if denom <= 0:
        return None
    bf = (495.0 / denom) - 450.0
    if not (2.0 <= bf <= 70.0):
        return None
    return round(bf, 1)


def serialize_tape_session(
    row: BodyMeasurementSession,
    measurements: list[BodyMeasurement],
) -> BodyMeasurementSessionEntry:
    active = [m for m in measurements if m.deleted_utc is None]
    parts = {m.part_key: round(float(m.value_cm), 2) for m in active}
    items = [
        BodyMeasurementPartDto(
            measurement_id=m.measurement_id,
            client_uuid=m.client_uuid,
            part_key=m.part_key,
            value_cm=round(float(m.value_cm), 2),
            source=cast(TapeSource, m.source),
            updated_utc=m.updated_utc,
        )
        for m in active
    ]
    return BodyMeasurementSessionEntry(
        session_id=row.session_id,
        client_uuid=row.client_uuid,
        user_id=row.user_id,
        local_date=row.local_date,
        measured_ts_utc=row.measured_ts_utc,
        source=cast(TapeSource, row.source),
        source_device_mac=row.source_device_mac,
        notes=row.notes,
        parts=parts,
        items=items,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def query_body_measurement_sessions(
    session: Session,
    user_id: int,
    *,
    from_date: str | None = None,
    to_date: str | None = None,
    limit: int = 365,
) -> tuple[list[BodyMeasurementSessionEntry], int]:
    stmt = select(BodyMeasurementSession).where(
        BodyMeasurementSession.user_id == user_id,
        BodyMeasurementSession.deleted_utc.is_(None),
    )
    count_stmt = select(func.count(BodyMeasurementSession.session_id)).where(
        BodyMeasurementSession.user_id == user_id,
        BodyMeasurementSession.deleted_utc.is_(None),
    )
    if from_date:
        stmt = stmt.where(BodyMeasurementSession.local_date >= from_date)
        count_stmt = count_stmt.where(BodyMeasurementSession.local_date >= from_date)
    if to_date:
        stmt = stmt.where(BodyMeasurementSession.local_date <= to_date)
        count_stmt = count_stmt.where(BodyMeasurementSession.local_date <= to_date)
    total = int(session.execute(count_stmt).scalar() or 0)
    rows = list(
        session.execute(
            stmt.order_by(
                BodyMeasurementSession.local_date.desc(),
                BodyMeasurementSession.measured_ts_utc.desc(),
                BodyMeasurementSession.session_id.desc(),
            ).limit(limit)
        )
        .scalars()
        .all()
    )
    if not rows:
        return [], total
    uuids = [r.client_uuid for r in rows]
    meas_rows = list(
        session.execute(
            select(BodyMeasurement).where(
                BodyMeasurement.user_id == user_id,
                BodyMeasurement.session_client_uuid.in_(uuids),
                BodyMeasurement.deleted_utc.is_(None),
            )
        )
        .scalars()
        .all()
    )
    by_sess: dict[str, list[BodyMeasurement]] = {}
    for m in meas_rows:
        by_sess.setdefault(m.session_client_uuid, []).append(m)
    return [serialize_tape_session(r, by_sess.get(r.client_uuid, [])) for r in rows], total


def query_tape_custom_parts(session: Session, user_id: int) -> list[TapeCustomPartEntry]:
    rows = list(
        session.execute(
            select(BodyTapeCustomPart)
            .where(
                BodyTapeCustomPart.user_id == user_id,
                BodyTapeCustomPart.deleted_utc.is_(None),
            )
            .order_by(BodyTapeCustomPart.slot_key.asc())
        )
        .scalars()
        .all()
    )
    return [
        TapeCustomPartEntry(
            custom_part_id=r.custom_part_id,
            client_uuid=r.client_uuid,
            slot_key=cast(TapeCustomSlotKey, r.slot_key),
            label=r.label,
            updated_utc=r.updated_utc,
        )
        for r in rows
        if r.slot_key in TAPE_CUSTOM_SLOTS
    ]


def query_tape_presets(session: Session, user_id: int) -> list[TapePresetEntry]:
    rows = list(
        session.execute(
            select(BodyTapePreset)
            .where(
                BodyTapePreset.user_id == user_id,
                BodyTapePreset.deleted_utc.is_(None),
            )
            .order_by(BodyTapePreset.sort_order.asc(), BodyTapePreset.preset_id.asc())
        )
        .scalars()
        .all()
    )
    out: list[TapePresetEntry] = []
    for r in rows:
        try:
            keys = json.loads(r.part_keys_json) if r.part_keys_json else []
            if not isinstance(keys, list):
                keys = []
        except ValueError:
            keys = []
        out.append(
            TapePresetEntry(
                preset_id=r.preset_id,
                client_uuid=r.client_uuid,
                name=r.name,
                part_keys=[str(k) for k in keys],
                sort_order=r.sort_order,
                updated_utc=r.updated_utc,
            )
        )
    return out


def _resolve_tape_range_dates(
    range_key: str,
    from_date: str | None,
    to_date: str | None,
    latest_date: str | None,
) -> tuple[str | None, str | None]:
    if from_date or to_date:
        return from_date, to_date
    if range_key == "all":
        return None, None
    anchor_str = latest_date or dt.date.today().isoformat()
    anchor = dt.date.fromisoformat(anchor_str)
    days_map = {"1d": 0, "30d": 29, "90d": 89, "1y": 364}
    days = days_map.get(range_key, 29)
    return (anchor - dt.timedelta(days=days)).isoformat(), anchor.isoformat()


def query_body_measurements_summary(
    session: Session,
    user_id: int,
    *,
    range_key: str = "30d",
    from_date: str | None = None,
    to_date: str | None = None,
    limit: int = 365,
) -> BodyMeasurementsSummaryResponse:
    user = session.get(User, user_id)
    _, _, tape_unit = resolve_profile_units(
        user.unit_system if user else "metric",
        user.weight_unit if user else None,
        user.height_unit if user else None,
        user.tape_unit if user else None,
    )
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
    effective_height_cm = (
        latest_height_row.height_cm
        if latest_height_row is not None
        else (user.height_cm if user else None)
    )
    sex = user.sex if user else None

    custom_parts = query_tape_custom_parts(session, user_id)
    presets = query_tape_presets(session, user_id)
    label_map = dict(TAPE_DEFAULT_LABELS)
    for cp in custom_parts:
        label_map[cp.slot_key] = cp.label

    all_sessions, total_count = query_body_measurement_sessions(session, user_id, limit=2000)
    latest_session = all_sessions[0] if all_sessions else None
    latest_date = latest_session.local_date if latest_session else None
    eff_from, eff_to = _resolve_tape_range_dates(range_key, from_date, to_date, latest_date)

    # Filter sessions for trend & list display
    filtered_sessions = [
        s
        for s in all_sessions
        if (eff_from is None or s.local_date >= eff_from)
        and (eff_to is None or s.local_date <= eff_to)
    ][:limit]

    # Build per-part chronological history (all_sessions is desc, so reverse to asc)
    part_history_asc: dict[str, list[tuple[str, float]]] = {}
    for s in reversed(all_sessions):
        for pkey, val_cm in s.parts.items():
            part_history_asc.setdefault(pkey, []).append((s.local_date, val_cm))

    latest_parts: dict[str, TapePartLatestDto] = {}
    biggest_impact: list[TapeBiggestImpactItem] = []

    for pkey, points in part_history_asc.items():
        l_date, l_val = points[-1]
        prev_val = points[-2][1] if len(points) >= 2 else None
        in_window = [
            (d, v)
            for d, v in points
            if (eff_from is None or d >= eff_from) and (eff_to is None or d <= eff_to)
        ]
        if range_key == "1d":
            start_val = prev_val
        elif len(in_window) >= 2:
            start_val = in_window[0][1]
        elif eff_from is not None:
            before_window = [v for d, v in points if d < eff_from]
            start_val = before_window[-1] if before_window else None
        else:
            start_val = points[0][1] if len(points) >= 2 else None

        delta_cm = round(l_val - start_val, 2) if start_val is not None else None
        delta_pct = (
            round((l_val - start_val) / start_val * 100.0, 1)
            if start_val is not None and start_val > 0
            else None
        )
        vals_for_stats = [v for _, v in in_window] if in_window else [v for _, v in points]
        label = label_map.get(pkey, pkey)
        latest_parts[pkey] = TapePartLatestDto(
            part_key=pkey,
            label=label,
            latest_cm=l_val,
            latest_date=l_date,
            previous_cm=prev_val,
            delta_cm=delta_cm,
            delta_pct=delta_pct,
            min_cm=min(vals_for_stats) if vals_for_stats else None,
            max_cm=max(vals_for_stats) if vals_for_stats else None,
            start_cm=start_val,
        )
        if start_val is not None and delta_cm is not None and delta_pct is not None:
            biggest_impact.append(
                TapeBiggestImpactItem(
                    part_key=pkey,
                    label=label,
                    start_cm=start_val,
                    latest_cm=l_val,
                    delta_cm=delta_cm,
                    delta_pct=delta_pct,
                )
            )

    biggest_impact.sort(key=lambda x: (abs(x.delta_pct), abs(x.delta_cm)), reverse=True)

    # Ratios from latest known parts
    def _val(key: str) -> float | None:
        dto = latest_parts.get(key)
        return dto.latest_cm if dto is not None else None

    waist_cm = _val("waist")
    hip_cm = _val("hip")
    neck_cm = _val("neck")
    chest_cm = _val("chest")
    shoulder_cm = _val("shoulder")

    whtr, whtr_status = compute_whtr(waist_cm, effective_height_cm)
    whr = compute_whr(waist_cm, hip_cm)
    chest_to_waist = (
        round(chest_cm / waist_cm, 2) if chest_cm and waist_cm and waist_cm > 0 else None
    )
    shoulder_to_waist = (
        round(shoulder_cm / waist_cm, 2) if shoulder_cm and waist_cm and waist_cm > 0 else None
    )
    navy_bf = compute_navy_body_fat_pct(
        height_cm=effective_height_cm,
        neck_cm=neck_cm,
        waist_cm=waist_cm,
        hip_cm=hip_cm,
        sex=sex,
    )
    ratios = TapeRatiosDto(
        whtr=whtr,
        whtr_status=whtr_status,
        whr=whr,
        chest_to_waist=chest_to_waist,
        shoulder_to_waist=shoulder_to_waist,
        navy_body_fat_pct=navy_bf,
    )

    # Limb symmetry (Right - Left)
    limb_specs = [
        ("biceps", "Biceps", "left_arm", "right_arm"),
        ("thigh", "Thighs", "left_thigh", "right_thigh"),
        ("calf", "Calves", "left_calf", "right_calf"),
    ]
    limb_symmetry: list[TapeLimbSymmetryDto] = []
    for limb_id, limb_label, l_key, r_key in limb_specs:
        left_val = _val(l_key)
        right_val = _val(r_key)
        diff = (
            round(right_val - left_val, 2)
            if left_val is not None and right_val is not None
            else None
        )
        abs_diff = abs(diff) if diff is not None else None
        max_limb = (
            max(left_val, right_val) if left_val is not None and right_val is not None else None
        )
        pct_diff = (
            round(diff / max_limb * 100.0, 1)
            if diff is not None and max_limb is not None and max_limb > 0
            else None
        )
        limb_symmetry.append(
            TapeLimbSymmetryDto(
                limb=limb_id,
                label=limb_label,
                left_part_key=l_key,
                right_part_key=r_key,
                left_cm=left_val,
                right_cm=right_val,
                diff_cm=diff,
                abs_diff_cm=abs_diff,
                pct_diff=pct_diff,
            )
        )

    # Daily collapsed ascending trend (latest session per day)
    by_date: dict[str, BodyMeasurementSessionEntry] = {}
    for s in filtered_sessions:
        if s.local_date not in by_date:
            by_date[s.local_date] = s
    trend = [TapeTrendPoint(local_date=d, parts=by_date[d].parts) for d in sorted(by_date.keys())]

    return BodyMeasurementsSummaryResponse(
        user_id=user_id,
        tape_unit=tape_unit,
        range_key=range_key,
        session_count=total_count,
        latest_session=latest_session,
        latest_parts=latest_parts,
        ratios=ratios,
        limb_symmetry=limb_symmetry,
        biggest_impact=biggest_impact,
        trend=trend,
        sessions=filtered_sessions,
        custom_parts=custom_parts,
        presets=presets,
    )

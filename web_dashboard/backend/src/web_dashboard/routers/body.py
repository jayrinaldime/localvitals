"""GET/POST/PUT/DELETE /api/v1/body endpoints for per-profile dated weight & height logs."""

from __future__ import annotations

import datetime as dt
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request
from sqlalchemy.orm import Session

from core.db.repository import WatchRepository
from core.queries.body import (
    query_body_height_logs,
    query_body_metrics_summary,
    query_body_weight_logs,
    serialize_height_log,
    serialize_weight_log,
)
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import (
    TAPE_CUSTOM_SLOTS,
    BodyHeightCreateRequest,
    BodyHeightListResponse,
    BodyHeightLogEntry,
    BodyHeightUpdateRequest,
    BodyMeasurementSessionCreateRequest,
    BodyMeasurementSessionDeleteResponse,
    BodyMeasurementSessionEntry,
    BodyMeasurementSessionListResponse,
    BodyMeasurementSessionUpdateRequest,
    BodyMeasurementsSummaryResponse,
    BodyMetricDeleteResponse,
    BodyMetricsSummaryResponse,
    BodyWeightCreateRequest,
    BodyWeightListResponse,
    BodyWeightLogEntry,
    BodyWeightUpdateRequest,
    TapeCustomPartEntry,
    TapeCustomPartUpsertRequest,
    TapePresetEntry,
    TapePresetUpsertRequest,
)
from core.queries.tape import (
    query_body_measurement_sessions,
    query_body_measurements_summary,
    query_tape_custom_parts,
    query_tape_presets,
    serialize_tape_session,
)

router = APIRouter(prefix="/api/v1/body", tags=["body"])


def _validate_iso_date(value: str) -> str:
    try:
        return dt.date.fromisoformat(value).isoformat()
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=f"Invalid ISO date: {value}") from exc


def _resolve_uid_or_404(session: Session, user_ref: str | None) -> int:
    resolved = resolve_user_in_session(session, user_ref)
    if resolved is None:
        if user_ref:
            raise HTTPException(status_code=404, detail=f"User profile '{user_ref}' not found")
        raise HTTPException(status_code=404, detail="No user profile exists yet.")
    return resolved.user_id


def _get_repo(request: Request) -> WatchRepository:
    return request.app.state.repo  # type: ignore[no-any-return]


@router.get("/summary", response_model=BodyMetricsSummaryResponse)
def get_body_summary(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
    range: Annotated[str, Query(pattern=r"^(1d|30d|90d|1y|all)$")] = "all",
    from_date: Annotated[str | None, Query(alias="from")] = None,
    to_date: Annotated[str | None, Query(alias="to")] = None,
    limit: Annotated[int, Query(ge=1, le=2000)] = 365,
) -> BodyMetricsSummaryResponse:
    f_date = _validate_iso_date(from_date) if from_date else None
    t_date = _validate_iso_date(to_date) if to_date else None
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_body_metrics_summary(
            sess,
            uid,
            range_key=range,
            from_date=f_date,
            to_date=t_date,
            limit=limit,
        )


# ------------------------------------------------------------------
# Weight Logs
# ------------------------------------------------------------------


@router.get("/weight", response_model=BodyWeightListResponse)
def list_weight_logs(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
    from_date: Annotated[str | None, Query(alias="from")] = None,
    to_date: Annotated[str | None, Query(alias="to")] = None,
    limit: Annotated[int, Query(ge=1, le=2000)] = 365,
) -> BodyWeightListResponse:
    f_date = _validate_iso_date(from_date) if from_date else None
    t_date = _validate_iso_date(to_date) if to_date else None
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        items, total = query_body_weight_logs(
            sess, uid, from_date=f_date, to_date=t_date, limit=limit
        )
        return BodyWeightListResponse(items=items, total=total)


@router.post("/weight", response_model=BodyWeightLogEntry, status_code=201)
def create_weight_log(
    request: Request,
    body: BodyWeightCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyWeightLogEntry:
    local_date = _validate_iso_date(body.local_date)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    row = repo.create_body_weight_log(
        user_id=uid,
        local_date=local_date,
        weight_kg=body.weight_kg,
        measured_ts_utc=body.measured_ts_utc,
        bmi=body.bmi,
        body_fat_pct=None if body.source == "manual" else body.body_fat_pct,
        source=body.source,
        notes=body.notes,
    )
    return serialize_weight_log(row)


@router.put("/weight/{log_id}", response_model=BodyWeightLogEntry)
def update_weight_log(
    request: Request,
    log_id: int,
    body: BodyWeightUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyWeightLogEntry:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    kwargs: dict[str, object] = {}
    for field_name in body.model_fields_set:
        val = getattr(body, field_name)
        if field_name == "local_date" and isinstance(val, str):
            val = _validate_iso_date(val)
        kwargs[field_name] = val
    repo = _get_repo(request)
    updated = repo.update_body_weight_log(log_id, user_id=uid, **kwargs)  # type: ignore[arg-type]
    if updated is None:
        raise HTTPException(status_code=404, detail=f"Weight log {log_id} not found")
    return serialize_weight_log(updated)


@router.delete("/weight/{log_id}", response_model=BodyMetricDeleteResponse)
def delete_weight_log(
    request: Request,
    log_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyMetricDeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    deleted = repo.delete_body_weight_log(log_id, user_id=uid)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"Weight log {log_id} not found")
    return BodyMetricDeleteResponse(log_id=log_id, deleted=True)


# ------------------------------------------------------------------
# Height Logs
# ------------------------------------------------------------------


@router.get("/height", response_model=BodyHeightListResponse)
def list_height_logs(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
    from_date: Annotated[str | None, Query(alias="from")] = None,
    to_date: Annotated[str | None, Query(alias="to")] = None,
    limit: Annotated[int, Query(ge=1, le=2000)] = 365,
) -> BodyHeightListResponse:
    f_date = _validate_iso_date(from_date) if from_date else None
    t_date = _validate_iso_date(to_date) if to_date else None
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        items, total = query_body_height_logs(
            sess, uid, from_date=f_date, to_date=t_date, limit=limit
        )
        return BodyHeightListResponse(items=items, total=total)


@router.post("/height", response_model=BodyHeightLogEntry, status_code=201)
def create_height_log(
    request: Request,
    body: BodyHeightCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyHeightLogEntry:
    local_date = _validate_iso_date(body.local_date)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    row = repo.create_body_height_log(
        user_id=uid,
        local_date=local_date,
        height_cm=body.height_cm,
        measured_ts_utc=body.measured_ts_utc,
        source=body.source,
        notes=body.notes,
    )
    return serialize_height_log(row)


@router.put("/height/{log_id}", response_model=BodyHeightLogEntry)
def update_height_log(
    request: Request,
    log_id: int,
    body: BodyHeightUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyHeightLogEntry:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    kwargs: dict[str, object] = {}
    for field_name in body.model_fields_set:
        val = getattr(body, field_name)
        if field_name == "local_date" and isinstance(val, str):
            val = _validate_iso_date(val)
        kwargs[field_name] = val
    repo = _get_repo(request)
    updated = repo.update_body_height_log(log_id, user_id=uid, **kwargs)  # type: ignore[arg-type]
    if updated is None:
        raise HTTPException(status_code=404, detail=f"Height log {log_id} not found")
    return serialize_height_log(updated)


@router.delete("/height/{log_id}", response_model=BodyMetricDeleteResponse)
def delete_height_log(
    request: Request,
    log_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyMetricDeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    deleted = repo.delete_body_height_log(log_id, user_id=uid)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"Height log {log_id} not found")
    return BodyMetricDeleteResponse(log_id=log_id, deleted=True)


# ------------------------------------------------------------------
# Body Tape Measurements, Custom Parts & Presets
# ------------------------------------------------------------------


@router.get("/measurements/summary", response_model=BodyMeasurementsSummaryResponse)
def get_body_measurements_summary(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
    range: Annotated[str, Query(pattern=r"^(1d|30d|90d|1y|all)$")] = "30d",
    from_date: Annotated[str | None, Query(alias="from")] = None,
    to_date: Annotated[str | None, Query(alias="to")] = None,
    limit: Annotated[int, Query(ge=1, le=2000)] = 365,
) -> BodyMeasurementsSummaryResponse:
    f_date = _validate_iso_date(from_date) if from_date else None
    t_date = _validate_iso_date(to_date) if to_date else None
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_body_measurements_summary(
            sess,
            uid,
            range_key=range,
            from_date=f_date,
            to_date=t_date,
            limit=limit,
        )


@router.get("/measurements", response_model=BodyMeasurementSessionListResponse)
def list_body_measurement_sessions(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
    from_date: Annotated[str | None, Query(alias="from")] = None,
    to_date: Annotated[str | None, Query(alias="to")] = None,
    limit: Annotated[int, Query(ge=1, le=2000)] = 365,
) -> BodyMeasurementSessionListResponse:
    f_date = _validate_iso_date(from_date) if from_date else None
    t_date = _validate_iso_date(to_date) if to_date else None
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        items, total = query_body_measurement_sessions(
            sess, uid, from_date=f_date, to_date=t_date, limit=limit
        )
        return BodyMeasurementSessionListResponse(items=items, total=total)


@router.post("/measurements", response_model=BodyMeasurementSessionEntry, status_code=201)
def create_body_measurement_session(
    request: Request,
    body: BodyMeasurementSessionCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyMeasurementSessionEntry:
    local_date = _validate_iso_date(body.local_date)
    for pkey, val in body.parts.items():
        if val <= 0 or val > 500:
            raise HTTPException(status_code=422, detail=f"Invalid measurement for {pkey}: {val}")
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    sess_row, meas_rows = repo.create_body_measurement_session(
        user_id=uid,
        local_date=local_date,
        parts={str(k): v for k, v in body.parts.items()},
        measured_ts_utc=body.measured_ts_utc,
        source=body.source,
        source_device_mac=body.source_device_mac,
        notes=body.notes,
        client_uuid=body.client_uuid,
    )
    return serialize_tape_session(sess_row, meas_rows)


@router.patch("/measurements/{session_id}", response_model=BodyMeasurementSessionEntry)
def update_body_measurement_session(
    request: Request,
    session_id: int,
    body: BodyMeasurementSessionUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyMeasurementSessionEntry:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    if body.parts is not None:
        for pkey, val in body.parts.items():
            if val is not None and (val <= 0 or val > 500):
                raise HTTPException(
                    status_code=422, detail=f"Invalid measurement for {pkey}: {val}"
                )
    kwargs: dict[str, object] = {}
    if "local_date" in body.model_fields_set and body.local_date is not None:
        kwargs["local_date"] = _validate_iso_date(body.local_date)
    if "measured_ts_utc" in body.model_fields_set and body.measured_ts_utc is not None:
        kwargs["measured_ts_utc"] = body.measured_ts_utc
    if "notes" in body.model_fields_set and body.notes is not None:
        kwargs["notes"] = body.notes
    if "parts" in body.model_fields_set:
        kwargs["parts"] = dict(body.parts) if body.parts is not None else None
    repo = _get_repo(request)
    updated = repo.update_body_measurement_session(session_id, user_id=uid, **kwargs)  # type: ignore[arg-type]
    if updated is None:
        raise HTTPException(status_code=404, detail=f"Measurement session {session_id} not found")
    return serialize_tape_session(updated[0], updated[1])


@router.delete("/measurements/{session_id}", response_model=BodyMeasurementSessionDeleteResponse)
def delete_body_measurement_session(
    request: Request,
    session_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> BodyMeasurementSessionDeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    deleted = repo.delete_body_measurement_session(session_id, user_id=uid)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"Measurement session {session_id} not found")
    return BodyMeasurementSessionDeleteResponse(session_id=session_id, deleted=True)


@router.get("/measurements/custom-parts", response_model=list[TapeCustomPartEntry])
def list_custom_tape_parts(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
) -> list[TapeCustomPartEntry]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_tape_custom_parts(sess, uid)


@router.put("/measurements/custom-parts/{slot_key}", response_model=TapeCustomPartEntry)
def upsert_custom_tape_part(
    request: Request,
    slot_key: str,
    body: TapeCustomPartUpsertRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> TapeCustomPartEntry:
    if slot_key not in TAPE_CUSTOM_SLOTS:
        raise HTTPException(status_code=422, detail=f"Invalid custom slot_key: {slot_key}")
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    row = repo.upsert_custom_tape_part(user_id=uid, slot_key=slot_key, label=body.label)
    return TapeCustomPartEntry(
        custom_part_id=row.custom_part_id,
        client_uuid=row.client_uuid,
        slot_key=row.slot_key,  # type: ignore[arg-type]
        label=row.label,
        updated_utc=row.updated_utc,
    )


@router.delete("/measurements/custom-parts/{slot_key}")
def delete_custom_tape_part(
    request: Request,
    slot_key: str,
    user_id: Annotated[str | None, Query()] = None,
) -> dict[str, object]:
    if slot_key not in TAPE_CUSTOM_SLOTS:
        raise HTTPException(status_code=422, detail=f"Invalid custom slot_key: {slot_key}")
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    deleted = repo.delete_custom_tape_part(user_id=uid, slot_key=slot_key)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"Custom slot {slot_key} not found")
    return {"slot_key": slot_key, "deleted": True}


@router.get("/measurements/presets", response_model=list[TapePresetEntry])
def list_tape_presets(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
) -> list[TapePresetEntry]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_tape_presets(sess, uid)


@router.post("/measurements/presets", response_model=TapePresetEntry, status_code=201)
def create_tape_preset(
    request: Request,
    body: TapePresetUpsertRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> TapePresetEntry:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    row = repo.upsert_tape_preset(
        user_id=uid,
        name=body.name,
        part_keys=list(body.part_keys),
        sort_order=body.sort_order,
    )
    import json

    return TapePresetEntry(
        preset_id=row.preset_id,
        client_uuid=row.client_uuid,
        name=row.name,
        part_keys=json.loads(row.part_keys_json) if row.part_keys_json else [],
        sort_order=row.sort_order,
        updated_utc=row.updated_utc,
    )


@router.put("/measurements/presets/{preset_id}", response_model=TapePresetEntry)
def update_tape_preset(
    request: Request,
    preset_id: int,
    body: TapePresetUpsertRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> TapePresetEntry:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    row = repo.upsert_tape_preset(
        user_id=uid,
        preset_id=preset_id,
        name=body.name,
        part_keys=list(body.part_keys),
        sort_order=body.sort_order,
    )
    import json

    return TapePresetEntry(
        preset_id=row.preset_id,
        client_uuid=row.client_uuid,
        name=row.name,
        part_keys=json.loads(row.part_keys_json) if row.part_keys_json else [],
        sort_order=row.sort_order,
        updated_utc=row.updated_utc,
    )


@router.delete("/measurements/presets/{preset_id}")
def delete_tape_preset(
    request: Request,
    preset_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> dict[str, object]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    repo = _get_repo(request)
    deleted = repo.delete_tape_preset(preset_id, user_id=uid)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"Tape preset {preset_id} not found")
    return {"preset_id": preset_id, "deleted": True}

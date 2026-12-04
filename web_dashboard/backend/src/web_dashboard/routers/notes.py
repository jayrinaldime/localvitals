"""GET/PUT/DELETE /api/v1/notes endpoints for daily notes and ground-truth sleep labels."""

from __future__ import annotations

import datetime as dt
import json
import time
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.analytics.metrics import resolve_effective_sleep
from core.db.models import DailyNote, SleepSession
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import (
    DailyNoteDeleteResponse,
    DailyNoteListResponse,
    DailyNoteResponse,
    DailyNoteUpsertRequest,
    NapWindow,
)

router = APIRouter(prefix="/api/v1/notes", tags=["notes"])


def _validate_iso_date(value: str) -> str:
    try:
        return dt.date.fromisoformat(value).isoformat()
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=f"Invalid ISO date: {value}") from exc


def _fmt_local_hhmm(ts_utc: int, tz_offset_min: int) -> str:
    local_dt = dt.datetime.fromtimestamp(ts_utc + tz_offset_min * 60, tz=dt.UTC)
    return f"{local_dt.hour:02d}:{local_dt.minute:02d}"


def _parse_json_naps(raw: str | None) -> list[NapWindow]:
    if not raw:
        return []
    try:
        loaded = json.loads(raw)
        if not isinstance(loaded, list):
            return []
        return [NapWindow.model_validate(item) for item in loaded]
    except Exception:
        return []


def _parse_json_tags(raw: str | None) -> list[str]:
    if not raw:
        return []
    try:
        loaded = json.loads(raw)
        if not isinstance(loaded, list):
            return []
        return [str(t) for t in loaded if isinstance(t, str) and t.strip()]
    except Exception:
        return []


def _resolve_uid_or_404(session: Session, user_ref: str | None) -> int:
    resolved = resolve_user_in_session(session, user_ref)
    if resolved is None:
        if user_ref:
            raise HTTPException(status_code=404, detail=f"User profile '{user_ref}' not found")
        raise HTTPException(status_code=404, detail="No user profile exists yet.")
    return resolved.user_id


def _load_watch_sleep_map(
    session: Session, user_id: int, dates: list[str]
) -> dict[str, tuple[int, str, str]]:
    if not dates:
        return {}
    rows = session.execute(
        select(SleepSession)
        .where(
            SleepSession.user_id == user_id,
            SleepSession.local_date.in_(dates),
            SleepSession.is_nap == 0,
        )
        .order_by(SleepSession.total_min.desc())
    ).scalars()
    result: dict[str, tuple[int, str, str]] = {}
    for s in rows:
        if s.local_date not in result:
            result[s.local_date] = (
                s.total_min,
                _fmt_local_hhmm(s.start_ts_utc, s.tz_offset_min),
                _fmt_local_hhmm(s.end_ts_utc, s.tz_offset_min),
            )
    return result


def _to_response(
    local_date: str,
    row: DailyNote | None,
    watch_sleep: tuple[int, str, str] | None,
) -> DailyNoteResponse:
    w_total, w_start, w_end = watch_sleep if watch_sleep else (None, None, None)
    if row is None:
        return DailyNoteResponse(
            local_date=local_date,
            exists=False,
            watch_sleep_total_min=w_total,
            watch_sleep_start=w_start,
            watch_sleep_end=w_end,
        )
    resolved = resolve_effective_sleep(row.actual_sleep_start, row.actual_sleep_end, w_start, w_end)
    return DailyNoteResponse(
        local_date=row.local_date,
        exists=True,
        actual_sleep_start=row.actual_sleep_start,
        actual_sleep_end=row.actual_sleep_end,
        actual_sleep_duration_min=resolved[2] if resolved is not None else None,
        actual_sleep_quality=row.actual_sleep_quality,
        nap_windows=_parse_json_naps(row.nap_windows_json),
        tags=_parse_json_tags(row.tags_json),
        notes=row.notes,
        watch_sleep_total_min=w_total,
        watch_sleep_start=w_start,
        watch_sleep_end=w_end,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


@router.get("", response_model=DailyNoteListResponse)
def list_notes(
    request: Request,
    start_date: Annotated[str | None, Query(description="Filter from YYYY-MM-DD")] = None,
    end_date: Annotated[str | None, Query(description="Filter to YYYY-MM-DD")] = None,
    q: Annotated[str | None, Query(description="Search notes and tags")] = None,
    limit: Annotated[int, Query(ge=1, le=365)] = 90,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> DailyNoteListResponse:
    ro_factory = request.app.state.session_factory
    with ro_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        if resolved is None:
            return DailyNoteListResponse(items=[], total=0)
        uid = resolved.user_id

        stmt = (
            select(DailyNote)
            .where(DailyNote.user_id == uid, DailyNote.deleted_utc.is_(None))
            .order_by(DailyNote.local_date.desc())
        )
        if start_date:
            stmt = stmt.where(DailyNote.local_date >= _validate_iso_date(start_date))
        if end_date:
            stmt = stmt.where(DailyNote.local_date <= _validate_iso_date(end_date))

        rows = list(session.execute(stmt).scalars())
        if q and q.strip():
            needle = q.strip().lower()
            rows = [
                r
                for r in rows
                if needle in r.notes.lower()
                or needle in (r.tags_json or "").lower()
                or needle in r.local_date
            ]
        total = len(rows)
        sliced = rows[:limit]
        watch_map = _load_watch_sleep_map(session, uid, [r.local_date for r in sliced])
        items = [_to_response(r.local_date, r, watch_map.get(r.local_date)) for r in sliced]
        return DailyNoteListResponse(items=items, total=total)


@router.get("/{local_date}", response_model=DailyNoteResponse)
def get_note(
    request: Request,
    local_date: str,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> DailyNoteResponse:
    target = _validate_iso_date(local_date)
    ro_factory = request.app.state.session_factory
    with ro_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        if resolved is None:
            return _to_response(target, None, None)
        uid = resolved.user_id
        row = session.get(DailyNote, (uid, target))
        if row is not None and row.deleted_utc is not None:
            row = None
        watch_map = _load_watch_sleep_map(session, uid, [target])
        return _to_response(target, row, watch_map.get(target))


@router.put("/{local_date}", response_model=DailyNoteResponse)
def upsert_note(
    request: Request,
    local_date: str,
    body: DailyNoteUpsertRequest,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> DailyNoteResponse:
    target = _validate_iso_date(local_date)
    now_utc = int(time.time())

    seen_tags: set[str] = set()
    clean_tags: list[str] = []
    for raw_tag in body.tags:
        t = raw_tag.strip().lower()
        if t and len(t) <= 32 and t not in seen_tags:
            seen_tags.add(t)
            clean_tags.append(t)

    naps_payload = [n.model_dump() for n in body.nap_windows]
    write_factory = request.app.state.write_session_factory
    with write_factory() as session:
        uid = _resolve_uid_or_404(session, user)
        existing = session.get(DailyNote, (uid, target))
        if existing is None:
            row = DailyNote(
                user_id=uid,
                local_date=target,
                actual_sleep_start=body.actual_sleep_start,
                actual_sleep_end=body.actual_sleep_end,
                actual_sleep_quality=body.actual_sleep_quality,
                nap_windows_json=json.dumps(naps_payload) if naps_payload else None,
                tags_json=json.dumps(clean_tags) if clean_tags else None,
                notes=body.notes.strip(),
                created_utc=now_utc,
                updated_utc=now_utc,
            )
            session.add(row)
        else:
            existing.actual_sleep_start = body.actual_sleep_start
            existing.actual_sleep_end = body.actual_sleep_end
            existing.actual_sleep_quality = body.actual_sleep_quality
            existing.nap_windows_json = json.dumps(naps_payload) if naps_payload else None
            existing.tags_json = json.dumps(clean_tags) if clean_tags else None
            existing.notes = body.notes.strip()
            existing.updated_utc = now_utc
            existing.deleted_utc = None
            row = existing
        session.commit()
        session.refresh(row)
        watch_map = _load_watch_sleep_map(session, uid, [target])
        return _to_response(target, row, watch_map.get(target))


@router.delete("/{local_date}", response_model=DailyNoteDeleteResponse)
def delete_note(
    request: Request,
    local_date: str,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> DailyNoteDeleteResponse:
    target = _validate_iso_date(local_date)
    write_factory = request.app.state.write_session_factory
    with write_factory() as session:
        uid = _resolve_uid_or_404(session, user)
        existing = session.get(DailyNote, (uid, target))
        if existing is None or existing.deleted_utc is not None:
            return DailyNoteDeleteResponse(local_date=target, deleted=False)
        now_utc = int(time.time())
        existing.deleted_utc = now_utc
        existing.updated_utc = now_utc
        session.commit()
        return DailyNoteDeleteResponse(local_date=target, deleted=True)

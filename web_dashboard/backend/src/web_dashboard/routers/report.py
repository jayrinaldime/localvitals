"""GET /api/v1/health-report endpoint for compact LLM-friendly health summaries."""

from __future__ import annotations

import datetime as dt
from typing import Annotated, Any

from fastapi import APIRouter, HTTPException, Query, Request

from core.db.connection import get_sync_version_token
from core.queries.report import build_health_report
from core.queries.schemas import TrendRangePreset

router = APIRouter(prefix="/api/v1", tags=["report"])


@router.get("/health-report")
def get_health_report(
    request: Request,
    range: Annotated[TrendRangePreset, Query(description="Trend window")] = "30d",
    date: Annotated[str | None, Query(description="Anchor date YYYY-MM-DD")] = None,
    step_goal: Annotated[int, Query(ge=500, le=100000)] = 8000,
    include_incomplete: Annotated[bool, Query()] = False,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    """Return a compact, storage-agnostic health intelligence JSON report."""
    target_date: str | None = None
    if date is not None:
        try:
            target_date = dt.date.fromisoformat(date).isoformat()
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=f"Invalid ISO date: {date}") from exc

    session_factory = request.app.state.session_factory
    with session_factory() as session:
        from core.queries.merge import resolve_user_in_session

        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        version = get_sync_version_token(session, user_id=uid)
        return build_health_report(
            session,
            range_preset=range,
            target_date=target_date,
            step_goal=step_goal,
            include_incomplete=include_incomplete,
            sync_version=version,
            user_ref=uid,
        )

"""Phase 2 Coach Analytics & Closed-Loop Intervention Memory API endpoints."""

from __future__ import annotations

import datetime as dt
from typing import Annotated, Any

from fastapi import APIRouter, HTTPException, Query, Request
from pydantic import BaseModel, Field

from core.analytics.coach import MODULE_RUNNERS, compute_data_readiness, run_coach_analytics
from core.queries.interventions import (
    VALID_DOMAINS,
    VALID_STATUSES,
    create_intervention,
    delete_intervention,
    list_interventions,
    update_intervention,
)
from core.queries.merge import resolve_user_in_session

router = APIRouter(prefix="/api/v1", tags=["analytics"])


class InterventionCreateBody(BaseModel):
    domain: str = Field(default="lifestyle")
    title: str = Field(min_length=1, max_length=200)
    change_summary: str = ""
    hypothesis: str = ""
    target_metric: str | None = None
    baseline_value: float | None = None
    evaluation_days: int = Field(default=14, ge=1, le=365)
    created_date: str | None = None


class InterventionUpdateBody(BaseModel):
    status: str | None = None
    outcome_notes: str | None = None
    outcome_value: float | None = None
    title: str | None = None
    change_summary: str | None = None
    hypothesis: str | None = None


def _resolve_uid(session: Any, user: str | None) -> int:
    resolved = resolve_user_in_session(session, user)
    if user is not None and resolved is None:
        raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
    if resolved is None:
        raise HTTPException(status_code=404, detail="No user profile found")
    return resolved.user_id


@router.get("/analytics/readiness")
def get_analytics_readiness(
    request: Request,
    date: Annotated[str | None, Query(description="Anchor date YYYY-MM-DD")] = None,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    if date is not None:
        try:
            date = dt.date.fromisoformat(date).isoformat()
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=f"Invalid ISO date: {date}") from exc

    with request.app.state.session_factory() as session:
        uid = _resolve_uid(session, user)
        return compute_data_readiness(session, uid, anchor_date=date)


@router.get("/analytics/coach")
def get_coach_analytics(
    request: Request,
    modules: Annotated[str, Query(description="Comma-separated modules or 'all'")] = "all",
    days: Annotated[int, Query(ge=7, le=365)] = 60,
    date: Annotated[str | None, Query(description="Anchor date YYYY-MM-DD")] = None,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    if date is not None:
        try:
            date = dt.date.fromisoformat(date).isoformat()
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=f"Invalid ISO date: {date}") from exc

    mod_list = [m.strip() for m in modules.split(",") if m.strip()]
    if "all" not in mod_list:
        unknown = [m for m in mod_list if m not in MODULE_RUNNERS]
        if unknown:
            raise HTTPException(
                status_code=422,
                detail=f"Unknown analytics module(s): {', '.join(unknown)}",
            )

    with request.app.state.session_factory() as session:
        uid = _resolve_uid(session, user)
        return run_coach_analytics(session, uid, modules=mod_list, days=days, anchor_date=date)


@router.get("/interventions")
def get_interventions(
    request: Request,
    status: Annotated[str | None, Query()] = None,
    domain: Annotated[str | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    if status is not None and status not in VALID_STATUSES:
        raise HTTPException(status_code=422, detail=f"Invalid status '{status}'")
    if domain is not None and domain not in VALID_DOMAINS:
        raise HTTPException(status_code=422, detail=f"Invalid domain '{domain}'")
    with request.app.state.session_factory() as session:
        uid = _resolve_uid(session, user)
        items = list_interventions(session, uid, status=status, domain=domain, limit=limit)
        return {"items": items, "count": len(items)}


@router.post("/interventions", status_code=201)
def post_intervention(
    request: Request,
    body: InterventionCreateBody,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    if body.domain not in VALID_DOMAINS:
        raise HTTPException(status_code=422, detail=f"Invalid domain '{body.domain}'")
    if body.created_date is not None:
        try:
            dt.date.fromisoformat(body.created_date)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail="Invalid created_date") from exc
    with request.app.state.write_session_factory() as session, session.begin():
        uid = _resolve_uid(session, user)
        return create_intervention(
            session,
            uid,
            domain=body.domain,
            title=body.title,
            change_summary=body.change_summary,
            hypothesis=body.hypothesis,
            target_metric=body.target_metric,
            baseline_value=body.baseline_value,
            evaluation_days=body.evaluation_days,
            created_date=body.created_date,
        )


@router.put("/interventions/{intervention_id}")
def put_intervention(
    request: Request,
    intervention_id: int,
    body: InterventionUpdateBody,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    if body.status is not None and body.status not in VALID_STATUSES:
        raise HTTPException(status_code=422, detail=f"Invalid status '{body.status}'")
    with request.app.state.write_session_factory() as session, session.begin():
        uid = _resolve_uid(session, user)
        updated = update_intervention(
            session,
            uid,
            intervention_id,
            status=body.status,
            outcome_notes=body.outcome_notes,
            outcome_value=body.outcome_value,
            title=body.title,
            change_summary=body.change_summary,
            hypothesis=body.hypothesis,
        )
        if updated is None:
            raise HTTPException(status_code=404, detail="Intervention not found")
        return updated


@router.delete("/interventions/{intervention_id}")
def remove_intervention(
    request: Request,
    intervention_id: int,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> dict[str, Any]:
    with request.app.state.write_session_factory() as session, session.begin():
        uid = _resolve_uid(session, user)
        ok = delete_intervention(session, uid, intervention_id)
        if not ok:
            raise HTTPException(status_code=404, detail="Intervention not found")
        return {"deleted": True, "intervention_id": intervention_id}

"""CRUD query helpers for closed-loop coaching interventions (`coach_interventions`)."""

from __future__ import annotations

import datetime as dt
import time
import uuid
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import CoachIntervention

VALID_DOMAINS = ("diet", "workout", "sleep", "lifestyle", "other")
VALID_STATUSES = (
    "active",
    "evaluated_worked",
    "evaluated_neutral",
    "evaluated_reverted",
    "cancelled",
)


def serialize_intervention(row: CoachIntervention) -> dict[str, Any]:
    return {
        "intervention_id": row.intervention_id,
        "user_id": row.user_id,
        "client_uuid": row.client_uuid,
        "created_date": row.created_date,
        "domain": row.domain,
        "title": row.title,
        "change_summary": row.change_summary,
        "hypothesis": row.hypothesis,
        "target_metric": row.target_metric,
        "baseline_value": row.baseline_value,
        "evaluation_days": row.evaluation_days,
        "evaluate_after_date": row.evaluate_after_date,
        "status": row.status,
        "outcome_notes": row.outcome_notes,
        "outcome_value": row.outcome_value,
        "evaluated_utc": row.evaluated_utc,
        "created_utc": row.created_utc,
        "updated_utc": row.updated_utc,
    }


def list_interventions(
    session: Session,
    user_id: int,
    *,
    status: str | None = None,
    domain: str | None = None,
    limit: int = 50,
) -> list[dict[str, Any]]:
    stmt = (
        select(CoachIntervention)
        .where(CoachIntervention.user_id == user_id, CoachIntervention.deleted_utc.is_(None))
        .order_by(CoachIntervention.created_date.desc(), CoachIntervention.intervention_id.desc())
        .limit(max(1, min(limit, 200)))
    )
    if status:
        stmt = stmt.where(CoachIntervention.status == status)
    if domain:
        stmt = stmt.where(CoachIntervention.domain == domain)
    rows = session.execute(stmt).scalars().all()
    return [serialize_intervention(r) for r in rows]


def create_intervention(
    session: Session,
    user_id: int,
    *,
    domain: str,
    title: str,
    change_summary: str = "",
    hypothesis: str = "",
    target_metric: str | None = None,
    baseline_value: float | None = None,
    evaluation_days: int = 14,
    created_date: str | None = None,
) -> dict[str, Any]:
    if domain not in VALID_DOMAINS:
        raise ValueError(f"Invalid domain '{domain}'; expected one of {VALID_DOMAINS}")
    if evaluation_days < 1 or evaluation_days > 365:
        raise ValueError("evaluation_days must be between 1 and 365")

    now_utc = int(time.time())
    anchor = (
        dt.date.fromisoformat(created_date)
        if created_date
        else dt.datetime.now(dt.UTC).date()
    )
    eval_date = (anchor + dt.timedelta(days=evaluation_days)).isoformat()

    row = CoachIntervention(
        user_id=user_id,
        client_uuid=str(uuid.uuid4()),
        created_date=anchor.isoformat(),
        domain=domain,
        title=title.strip()[:200],
        change_summary=change_summary.strip(),
        hypothesis=hypothesis.strip(),
        target_metric=target_metric.strip()[:64] if target_metric else None,
        baseline_value=baseline_value,
        evaluation_days=evaluation_days,
        evaluate_after_date=eval_date,
        status="active",
        created_utc=now_utc,
        updated_utc=now_utc,
    )
    session.add(row)
    session.flush()
    return serialize_intervention(row)


def update_intervention(
    session: Session,
    user_id: int,
    intervention_id: int,
    *,
    status: str | None = None,
    outcome_notes: str | None = None,
    outcome_value: float | None = None,
    title: str | None = None,
    change_summary: str | None = None,
    hypothesis: str | None = None,
) -> dict[str, Any] | None:
    row = session.execute(
        select(CoachIntervention).where(
            CoachIntervention.intervention_id == intervention_id,
            CoachIntervention.user_id == user_id,
            CoachIntervention.deleted_utc.is_(None),
        )
    ).scalar_one_or_none()
    if row is None:
        return None

    now_utc = int(time.time())
    if status is not None:
        if status not in VALID_STATUSES:
            raise ValueError(f"Invalid status '{status}'; expected one of {VALID_STATUSES}")
        row.status = status
        if status != "active" and row.evaluated_utc is None:
            row.evaluated_utc = now_utc
    if outcome_notes is not None:
        row.outcome_notes = outcome_notes.strip()
    if outcome_value is not None:
        row.outcome_value = outcome_value
    if title is not None:
        row.title = title.strip()[:200]
    if change_summary is not None:
        row.change_summary = change_summary.strip()
    if hypothesis is not None:
        row.hypothesis = hypothesis.strip()
    row.updated_utc = now_utc
    session.flush()
    return serialize_intervention(row)


def delete_intervention(session: Session, user_id: int, intervention_id: int) -> bool:
    row = session.execute(
        select(CoachIntervention).where(
            CoachIntervention.intervention_id == intervention_id,
            CoachIntervention.user_id == user_id,
            CoachIntervention.deleted_utc.is_(None),
        )
    ).scalar_one_or_none()
    if row is None:
        return False
    now_utc = int(time.time())
    row.deleted_utc = now_utc
    row.updated_utc = now_utc
    session.flush()
    return True

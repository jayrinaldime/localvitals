"""Workout & Gym REST API endpoints (/api/v1/workouts/*)."""

from __future__ import annotations

import datetime as dt
import time
import uuid
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, Request
from pydantic import BaseModel, Field, field_validator
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    WorkoutExercise,
    WorkoutHrSample,
    WorkoutPlan,
    WorkoutPlanItem,
    WorkoutSchedule,
    WorkoutSession,
    WorkoutSessionItem,
    WorkoutSet,
)
from core.db.repository import WatchRepository
from core.queries.merge import resolve_user_in_session
from core.queries.workouts import (
    ExerciseHistoryDto,
    WeeklyVolumeDto,
    query_exercise_history_and_prs,
    query_weekly_volume,
    query_weekly_volume_series,
    seed_beginner_exercises,
)

router = APIRouter(prefix="/api/v1/workouts", tags=["workouts"])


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


def _validate_https_url(v: str | None) -> str | None:
    if v is None:
        return None
    cleaned = v.strip()
    if not cleaned:
        return None
    if not cleaned.lower().startswith("https://"):
        raise ValueError("demo_video_url must use https:// scheme")
    return cleaned


# ------------------------------------------------------------------
# Schemas
# ------------------------------------------------------------------


class ExerciseUpsertRequest(BaseModel):
    client_uuid: str | None = Field(default=None, min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=200)
    muscle_group: str = Field(min_length=1, max_length=40)
    target_muscle: str | None = Field(default=None, max_length=64)
    equipment_type: str = Field(default="machine", min_length=1, max_length=40)
    weight_basis: Literal["total", "per_hand", "bodyweight"] = "total"
    machine_notes: str = ""
    form_cues: str = ""
    demo_video_url: str | None = Field(default=None, max_length=500)
    is_archived: bool = False

    @field_validator("demo_video_url")
    @classmethod
    def _check_https(cls, v: str | None) -> str | None:
        return _validate_https_url(v)


class ExerciseResponse(BaseModel):
    exercise_id: int
    user_id: int
    client_uuid: str | None
    name: str
    muscle_group: str
    target_muscle: str | None
    equipment_type: str
    weight_basis: str
    machine_notes: str
    form_cues: str
    demo_video_url: str | None
    is_archived: bool
    created_utc: int
    updated_utc: int


class PlanItemUpsertRequest(BaseModel):
    client_uuid: str | None = Field(default=None, min_length=8, max_length=36)
    exercise_id: int
    exercise_order: int = 0
    purpose: str = ""
    target_sets: int | None = Field(default=None, gt=0)
    target_reps_min: int | None = Field(default=None, gt=0)
    target_reps_max: int | None = Field(default=None, gt=0)
    target_weight_kg: float | None = Field(default=None, ge=0.0)
    rest_sec: int | None = Field(default=None, ge=0)
    target_duration_sec: int | None = Field(default=None, gt=0)
    target_distance_m: int | None = Field(default=None, gt=0)
    target_hr_zone: int | None = Field(default=None, ge=1, le=5)
    notes: str = ""


class PlanItemResponse(BaseModel):
    plan_item_id: int
    client_uuid: str | None
    plan_id: int
    exercise_id: int
    exercise_order: int
    purpose: str
    target_sets: int | None
    target_reps_min: int | None
    target_reps_max: int | None
    target_weight_kg: float | None
    rest_sec: int | None
    target_duration_sec: int | None
    target_distance_m: int | None
    target_hr_zone: int | None
    notes: str


class PlanUpsertRequest(BaseModel):
    client_uuid: str | None = Field(default=None, min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=200)
    workout_type: Literal["cardio", "strength", "mixed"] = "strength"
    goal: Literal["strength", "hypertrophy", "fat_loss", "endurance", "general_fitness"] = (
        "general_fitness"
    )
    goal_description: str = ""
    source: Literal["manual", "ai_generated"] = "manual"
    is_active: bool = True
    notes: str = ""
    items: list[PlanItemUpsertRequest] = Field(default_factory=list)


class PlanResponse(BaseModel):
    plan_id: int
    user_id: int
    client_uuid: str | None
    name: str
    workout_type: str
    goal: str
    goal_description: str
    source: str
    is_active: bool
    notes: str
    item_count: int = 0
    completed_item_count: int = 0
    created_utc: int
    updated_utc: int
    items: list[PlanItemResponse]


class ScheduleEntryRequest(BaseModel):
    client_uuid: str | None = Field(default=None, min_length=8, max_length=36)
    schedule_type: Literal["weekly", "date_override"] = "weekly"
    day_of_week: int | None = Field(default=None, ge=0, le=6)
    local_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    plan_id: int | None = None
    slot_order: int = 0
    is_active: bool = True
    notes: str = ""


class ScheduleResponse(BaseModel):
    schedule_id: int
    user_id: int
    client_uuid: str | None
    schedule_type: str
    day_of_week: int | None
    local_date: str | None
    plan_id: int | None
    slot_order: int
    is_active: bool
    notes: str
    updated_utc: int


class SessionSetIn(BaseModel):
    client_uuid: str | None = None
    set_number: int = Field(ge=1)
    set_type: Literal["warmup", "working", "drop", "failure"] = "working"
    weight_kg: float = Field(default=0.0, ge=0.0)
    reps: int | None = Field(default=None, gt=0)
    duration_sec: int | None = Field(default=None, gt=0)
    rpe: float | None = Field(default=None, ge=1.0, le=10.0)
    rest_sec: int | None = Field(default=None, ge=0)
    completed_ts_utc: int | None = None
    notes: str = ""


class SessionItemIn(BaseModel):
    client_uuid: str | None = None
    exercise_id: int
    plan_item_id: int | None = None
    item_type: Literal["strength", "cardio", "timed"] = "strength"
    status: Literal["pending", "in_progress", "completed", "skipped"] = "completed"
    planned_order: int = 0
    execution_order: int | None = None
    started_ts_utc: int | None = None
    completed_ts_utc: int | None = None
    duration_sec: int | None = Field(default=None, ge=0)
    distance_m: int | None = Field(default=None, ge=0)
    calories_burned: float | None = Field(default=None, ge=0.0)
    avg_speed_kmh: float | None = Field(default=None, ge=0.0)
    avg_incline_pct: float | None = Field(default=None, ge=0.0)
    avg_hr_bpm: int | None = None
    max_hr_bpm: int | None = None
    notes: str = ""
    sets: list[SessionSetIn] = Field(default_factory=list)


class HrSampleIn(BaseModel):
    measured_ts_utc: int
    bpm: int = Field(ge=30, le=240)
    hr_zone: int | None = Field(default=None, ge=1, le=5)


class SessionUpsertRequest(BaseModel):
    client_uuid: str | None = None
    plan_id: int | None = None
    source_device_mac: str | None = None
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    tz_offset_min: int = Field(default=0, ge=-720, le=840)
    workout_type: Literal["cardio", "strength", "mixed"] = "strength"
    workout_subtype: str = Field(default="gym", max_length=40)
    title: str = Field(default="", max_length=200)
    start_ts_utc: int
    end_ts_utc: int | None = None
    active_duration_sec: int = Field(default=0, ge=0)
    calories_burned: float | None = Field(default=None, ge=0.0)
    calories_source: Literal["watch", "machine", "manual", "estimated"] = "estimated"
    distance_m: int | None = Field(default=None, ge=0)
    avg_speed_kmh: float | None = Field(default=None, ge=0.0)
    avg_incline_pct: float | None = Field(default=None, ge=0.0)
    avg_hr_bpm: int | None = None
    max_hr_bpm: int | None = None
    min_hr_bpm: int | None = None
    notes: str = ""
    items: list[SessionItemIn] = Field(default_factory=list)
    hr_samples: list[HrSampleIn] = Field(default_factory=list)


class SessionSummaryResponse(BaseModel):
    session_id: int
    user_id: int
    client_uuid: str | None
    plan_id: int | None
    source_device_mac: str | None
    local_date: str
    tz_offset_min: int
    workout_type: str
    workout_subtype: str
    title: str
    start_ts_utc: int
    end_ts_utc: int | None
    active_duration_sec: int
    calories_burned: float | None
    calories_source: str
    distance_m: int | None
    avg_speed_kmh: float | None
    avg_incline_pct: float | None
    avg_hr_bpm: int | None
    max_hr_bpm: int | None
    min_hr_bpm: int | None
    notes: str
    item_count: int = 0
    completed_item_count: int = 0
    created_utc: int
    updated_utc: int


class SessionSetResponse(BaseModel):
    set_id: int
    client_uuid: str | None
    exercise_id: int
    set_number: int
    set_type: str
    weight_kg: float
    reps: int | None
    duration_sec: int | None
    rpe: float | None
    rest_sec: int | None
    completed_ts_utc: int | None
    notes: str


class SessionItemResponse(BaseModel):
    session_item_id: int
    client_uuid: str | None
    exercise_id: int
    plan_item_id: int | None
    item_type: str
    status: str
    planned_order: int
    execution_order: int | None
    started_ts_utc: int | None
    completed_ts_utc: int | None
    duration_sec: int | None
    distance_m: int | None
    calories_burned: float | None
    avg_speed_kmh: float | None
    avg_incline_pct: float | None
    avg_hr_bpm: int | None
    max_hr_bpm: int | None
    notes: str
    sets: list[SessionSetResponse]


class SessionDetailResponse(SessionSummaryResponse):
    items: list[SessionItemResponse]
    hr_samples: list[HrSampleIn]


# ------------------------------------------------------------------
# Helpers
# ------------------------------------------------------------------


def _serialize_exercise(r: WorkoutExercise) -> ExerciseResponse:
    return ExerciseResponse(
        exercise_id=r.exercise_id,
        user_id=r.user_id,
        client_uuid=r.client_uuid,
        name=r.name,
        muscle_group=r.muscle_group,
        target_muscle=r.target_muscle,
        equipment_type=r.equipment_type,
        weight_basis=r.weight_basis,
        machine_notes=r.machine_notes,
        form_cues=r.form_cues,
        demo_video_url=r.demo_video_url,
        is_archived=bool(r.is_archived),
        created_utc=r.created_utc,
        updated_utc=r.updated_utc,
    )


def _serialize_plan(sess: Session, plan: WorkoutPlan) -> PlanResponse:
    items = sess.scalars(
        select(WorkoutPlanItem)
        .where(
            WorkoutPlanItem.plan_id == plan.plan_id,
            WorkoutPlanItem.deleted_utc.is_(None),
        )
        .order_by(WorkoutPlanItem.exercise_order.asc())
    ).all()
    return PlanResponse(
        plan_id=plan.plan_id,
        user_id=plan.user_id,
        client_uuid=plan.client_uuid,
        name=plan.name,
        workout_type=plan.workout_type,
        goal=plan.goal,
        goal_description=plan.goal_description,
        source=plan.source,
        is_active=bool(plan.is_active),
        notes=plan.notes,
        created_utc=plan.created_utc,
        updated_utc=plan.updated_utc,
        items=[
            PlanItemResponse(
                plan_item_id=it.plan_item_id,
                client_uuid=it.client_uuid,
                plan_id=it.plan_id,
                exercise_id=it.exercise_id,
                exercise_order=it.exercise_order,
                purpose=it.purpose,
                target_sets=it.target_sets,
                target_reps_min=it.target_reps_min,
                target_reps_max=it.target_reps_max,
                target_weight_kg=it.target_weight_kg,
                rest_sec=it.rest_sec,
                target_duration_sec=it.target_duration_sec,
                target_distance_m=it.target_distance_m,
                target_hr_zone=it.target_hr_zone,
                notes=it.notes,
            )
            for it in items
        ],
    )


def _serialize_session_summary(
    r: WorkoutSession,
    *,
    item_count: int = 0,
    completed_item_count: int = 0,
) -> SessionSummaryResponse:
    return SessionSummaryResponse(
        session_id=r.session_id,
        user_id=r.user_id,
        client_uuid=r.client_uuid,
        plan_id=r.plan_id,
        source_device_mac=r.source_device_mac,
        local_date=r.local_date,
        tz_offset_min=r.tz_offset_min,
        workout_type=r.workout_type,
        workout_subtype=r.workout_subtype,
        title=r.title,
        start_ts_utc=r.start_ts_utc,
        end_ts_utc=r.end_ts_utc,
        active_duration_sec=r.active_duration_sec,
        calories_burned=r.calories_burned,
        calories_source=r.calories_source,
        distance_m=r.distance_m,
        avg_speed_kmh=r.avg_speed_kmh,
        avg_incline_pct=r.avg_incline_pct,
        avg_hr_bpm=r.avg_hr_bpm,
        max_hr_bpm=r.max_hr_bpm,
        min_hr_bpm=r.min_hr_bpm,
        notes=r.notes,
        item_count=item_count,
        completed_item_count=completed_item_count,
        created_utc=r.created_utc,
        updated_utc=r.updated_utc,
    )


# ------------------------------------------------------------------
# Exercise Endpoints
# ------------------------------------------------------------------


@router.get("/exercises", response_model=list[ExerciseResponse])
def list_exercises(
    request: Request,
    user: Annotated[str | None, Query()] = None,
) -> list[ExerciseResponse]:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        rows = sess.scalars(
            select(WorkoutExercise)
            .where(
                WorkoutExercise.user_id == uid,
                WorkoutExercise.deleted_utc.is_(None),
            )
            .order_by(WorkoutExercise.muscle_group.asc(), WorkoutExercise.name.asc())
        ).all()
        return [_serialize_exercise(r) for r in rows]


@router.post("/exercises", response_model=ExerciseResponse)
def create_exercise(
    request: Request,
    body: ExerciseUpsertRequest,
    user: Annotated[str | None, Query()] = None,
) -> ExerciseResponse:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        row = WorkoutExercise(
            user_id=uid,
            client_uuid=body.client_uuid or str(uuid.uuid4()),
            name=body.name.strip(),
            muscle_group=body.muscle_group.strip(),
            target_muscle=body.target_muscle,
            equipment_type=body.equipment_type.strip(),
            weight_basis=body.weight_basis,
            machine_notes=body.machine_notes,
            form_cues=body.form_cues,
            demo_video_url=body.demo_video_url,
            is_archived=1 if body.is_archived else 0,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(row)
        sess.flush()
        return _serialize_exercise(row)


@router.put("/exercises/{exercise_id}", response_model=ExerciseResponse)
def update_exercise(
    request: Request,
    exercise_id: int,
    body: ExerciseUpsertRequest,
    user: Annotated[str | None, Query()] = None,
) -> ExerciseResponse:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        row = sess.scalar(
            select(WorkoutExercise).where(
                WorkoutExercise.exercise_id == exercise_id,
                WorkoutExercise.user_id == uid,
                WorkoutExercise.deleted_utc.is_(None),
            )
        )
        if row is None:
            raise HTTPException(status_code=404, detail="Exercise not found")
        row.name = body.name.strip()
        row.muscle_group = body.muscle_group.strip()
        row.target_muscle = body.target_muscle
        row.equipment_type = body.equipment_type.strip()
        row.weight_basis = body.weight_basis
        row.machine_notes = body.machine_notes
        row.form_cues = body.form_cues
        row.demo_video_url = body.demo_video_url
        row.is_archived = 1 if body.is_archived else 0
        row.updated_utc = now_utc
        return _serialize_exercise(row)


@router.delete("/exercises/{exercise_id}")
def delete_exercise(
    request: Request,
    exercise_id: int,
    user: Annotated[str | None, Query()] = None,
) -> dict[str, str]:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        row = sess.scalar(
            select(WorkoutExercise).where(
                WorkoutExercise.exercise_id == exercise_id,
                WorkoutExercise.user_id == uid,
                WorkoutExercise.deleted_utc.is_(None),
            )
        )
        if row is None:
            raise HTTPException(status_code=404, detail="Exercise not found")
        row.deleted_utc = now_utc
        row.updated_utc = now_utc
        return {"status": "deleted"}


@router.get("/exercises/{exercise_id}/history", response_model=ExerciseHistoryDto)
def get_exercise_history(
    request: Request,
    exercise_id: int,
    user: Annotated[str | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
) -> ExerciseHistoryDto:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        try:
            return query_exercise_history_and_prs(sess, uid, exercise_id, limit=limit)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc


@router.post("/exercises/seed-starter", response_model=list[ExerciseResponse])
def seed_starter_exercises(
    request: Request,
    user: Annotated[str | None, Query()] = None,
) -> list[ExerciseResponse]:
    repo = _get_repo(request)
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        created = seed_beginner_exercises(sess, uid)
        return [_serialize_exercise(r) for r in created]


# ------------------------------------------------------------------
# Volume Endpoint
# ------------------------------------------------------------------


@router.get("/volume/weekly", response_model=WeeklyVolumeDto)
def get_weekly_volume(
    request: Request,
    start: Annotated[str | None, Query()] = None,
    end: Annotated[str | None, Query()] = None,
    weeks: Annotated[int | None, Query(ge=1, le=52)] = None,
    user: Annotated[str | None, Query()] = None,
) -> WeeklyVolumeDto:
    start_iso = _validate_iso_date(start) if start else None
    end_iso = _validate_iso_date(end) if end else None
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        if weeks is not None or not (start_iso and end_iso):
            return query_weekly_volume_series(
                sess,
                uid,
                weeks=weeks or 8,
                end_date=end_iso,
            )
        return query_weekly_volume(sess, uid, start_iso, end_iso)


# ------------------------------------------------------------------
# Plan Endpoints
# ------------------------------------------------------------------


@router.get("/plans", response_model=list[PlanResponse])
def list_plans(
    request: Request,
    user: Annotated[str | None, Query()] = None,
) -> list[PlanResponse]:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        plans = sess.scalars(
            select(WorkoutPlan)
            .where(
                WorkoutPlan.user_id == uid,
                WorkoutPlan.deleted_utc.is_(None),
            )
            .order_by(WorkoutPlan.name.asc())
        ).all()
        return [_serialize_plan(sess, p) for p in plans]


@router.post("/plans", response_model=PlanResponse)
def create_plan(
    request: Request,
    body: PlanUpsertRequest,
    user: Annotated[str | None, Query()] = None,
) -> PlanResponse:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        plan = WorkoutPlan(
            user_id=uid,
            client_uuid=body.client_uuid or str(uuid.uuid4()),
            name=body.name.strip(),
            workout_type=body.workout_type,
            goal=body.goal,
            goal_description=body.goal_description,
            source=body.source,
            is_active=1 if body.is_active else 0,
            notes=body.notes,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(plan)
        sess.flush()
        for idx, it in enumerate(body.items):
            sess.add(
                WorkoutPlanItem(
                    user_id=uid,
                    client_uuid=it.client_uuid or str(uuid.uuid4()),
                    plan_id=plan.plan_id,
                    exercise_id=it.exercise_id,
                    exercise_order=it.exercise_order if it.exercise_order else idx,
                    purpose=it.purpose,
                    target_sets=it.target_sets,
                    target_reps_min=it.target_reps_min,
                    target_reps_max=it.target_reps_max,
                    target_weight_kg=it.target_weight_kg,
                    rest_sec=it.rest_sec,
                    target_duration_sec=it.target_duration_sec,
                    target_distance_m=it.target_distance_m,
                    target_hr_zone=it.target_hr_zone,
                    notes=it.notes,
                    created_utc=now_utc,
                    updated_utc=now_utc,
                )
            )
        sess.flush()
        return _serialize_plan(sess, plan)


@router.put("/plans/{plan_id}", response_model=PlanResponse)
def update_plan(
    request: Request,
    plan_id: int,
    body: PlanUpsertRequest,
    user: Annotated[str | None, Query()] = None,
) -> PlanResponse:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        plan = sess.scalar(
            select(WorkoutPlan).where(
                WorkoutPlan.plan_id == plan_id,
                WorkoutPlan.user_id == uid,
                WorkoutPlan.deleted_utc.is_(None),
            )
        )
        if plan is None:
            raise HTTPException(status_code=404, detail="Workout plan not found")
        plan.name = body.name.strip()
        plan.workout_type = body.workout_type
        plan.goal = body.goal
        plan.goal_description = body.goal_description
        plan.source = body.source
        plan.is_active = 1 if body.is_active else 0
        plan.notes = body.notes
        plan.updated_utc = now_utc

        existing_items = sess.scalars(
            select(WorkoutPlanItem).where(
                WorkoutPlanItem.plan_id == plan.plan_id,
                WorkoutPlanItem.deleted_utc.is_(None),
            )
        ).all()
        for old in existing_items:
            old.deleted_utc = now_utc
            old.updated_utc = now_utc

        for idx, it in enumerate(body.items):
            sess.add(
                WorkoutPlanItem(
                    user_id=uid,
                    client_uuid=it.client_uuid or str(uuid.uuid4()),
                    plan_id=plan.plan_id,
                    exercise_id=it.exercise_id,
                    exercise_order=it.exercise_order if it.exercise_order else idx,
                    purpose=it.purpose,
                    target_sets=it.target_sets,
                    target_reps_min=it.target_reps_min,
                    target_reps_max=it.target_reps_max,
                    target_weight_kg=it.target_weight_kg,
                    rest_sec=it.rest_sec,
                    target_duration_sec=it.target_duration_sec,
                    target_distance_m=it.target_distance_m,
                    target_hr_zone=it.target_hr_zone,
                    notes=it.notes,
                    created_utc=now_utc,
                    updated_utc=now_utc,
                )
            )
        sess.flush()
        return _serialize_plan(sess, plan)


@router.delete("/plans/{plan_id}")
def delete_plan(
    request: Request,
    plan_id: int,
    user: Annotated[str | None, Query()] = None,
) -> dict[str, str]:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        plan = sess.scalar(
            select(WorkoutPlan).where(
                WorkoutPlan.plan_id == plan_id,
                WorkoutPlan.user_id == uid,
                WorkoutPlan.deleted_utc.is_(None),
            )
        )
        if plan is None:
            raise HTTPException(status_code=404, detail="Workout plan not found")
        plan.deleted_utc = now_utc
        plan.updated_utc = now_utc
        return {"status": "deleted"}


# ------------------------------------------------------------------
# Schedule Endpoints
# ------------------------------------------------------------------


@router.get("/schedule", response_model=list[ScheduleResponse])
def list_schedule(
    request: Request,
    user: Annotated[str | None, Query()] = None,
) -> list[ScheduleResponse]:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        rows = sess.scalars(
            select(WorkoutSchedule)
            .where(
                WorkoutSchedule.user_id == uid,
                WorkoutSchedule.deleted_utc.is_(None),
            )
            .order_by(WorkoutSchedule.day_of_week.asc(), WorkoutSchedule.slot_order.asc())
        ).all()
        return [
            ScheduleResponse(
                schedule_id=r.schedule_id,
                user_id=r.user_id,
                client_uuid=r.client_uuid,
                schedule_type=r.schedule_type,
                day_of_week=r.day_of_week,
                local_date=r.local_date,
                plan_id=r.plan_id,
                slot_order=r.slot_order,
                is_active=bool(r.is_active),
                notes=r.notes,
                updated_utc=r.updated_utc,
            )
            for r in rows
        ]


@router.put("/schedule", response_model=list[ScheduleResponse])
def replace_schedule(
    request: Request,
    entries: list[ScheduleEntryRequest],
    user: Annotated[str | None, Query()] = None,
) -> list[ScheduleResponse]:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        all_rows = sess.scalars(select(WorkoutSchedule).where(WorkoutSchedule.user_id == uid)).all()
        by_uuid: dict[str, WorkoutSchedule] = {
            r.client_uuid: r for r in all_rows if r.client_uuid is not None
        }
        for old in all_rows:
            if old.deleted_utc is None:
                old.deleted_utc = now_utc
                old.updated_utc = now_utc

        result_rows: list[WorkoutSchedule] = []
        seen_uuids: set[str] = set()
        for entry in entries:
            cid = entry.client_uuid
            if cid is not None and cid in seen_uuids:
                cid = str(uuid.uuid4())
            if cid is not None and cid in by_uuid:
                row = by_uuid[cid]
                row.schedule_type = entry.schedule_type
                row.day_of_week = entry.day_of_week
                row.local_date = entry.local_date
                row.plan_id = entry.plan_id
                row.slot_order = entry.slot_order
                row.is_active = 1 if entry.is_active else 0
                row.notes = entry.notes
                row.deleted_utc = None
                row.updated_utc = now_utc
            else:
                cid = cid or str(uuid.uuid4())
                row = WorkoutSchedule(
                    user_id=uid,
                    client_uuid=cid,
                    schedule_type=entry.schedule_type,
                    day_of_week=entry.day_of_week,
                    local_date=entry.local_date,
                    plan_id=entry.plan_id,
                    slot_order=entry.slot_order,
                    is_active=1 if entry.is_active else 0,
                    notes=entry.notes,
                    created_utc=now_utc,
                    updated_utc=now_utc,
                )
                sess.add(row)
                by_uuid[cid] = row
            seen_uuids.add(cid)
            result_rows.append(row)
        sess.flush()
        return [
            ScheduleResponse(
                schedule_id=r.schedule_id,
                user_id=r.user_id,
                client_uuid=r.client_uuid,
                schedule_type=r.schedule_type,
                day_of_week=r.day_of_week,
                local_date=r.local_date,
                plan_id=r.plan_id,
                slot_order=r.slot_order,
                is_active=bool(r.is_active),
                notes=r.notes,
                updated_utc=r.updated_utc,
            )
            for r in result_rows
        ]


# ------------------------------------------------------------------
# Session Endpoints
# ------------------------------------------------------------------


@router.get("/sessions", response_model=list[SessionSummaryResponse])
def list_sessions(
    request: Request,
    start: Annotated[str | None, Query()] = None,
    end: Annotated[str | None, Query()] = None,
    user: Annotated[str | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=500)] = 100,
) -> list[SessionSummaryResponse]:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        stmt = select(WorkoutSession).where(
            WorkoutSession.user_id == uid,
            WorkoutSession.deleted_utc.is_(None),
        )
        if start:
            stmt = stmt.where(WorkoutSession.local_date >= _validate_iso_date(start))
        if end:
            stmt = stmt.where(WorkoutSession.local_date <= _validate_iso_date(end))
        rows = sess.scalars(stmt.order_by(WorkoutSession.start_ts_utc.desc()).limit(limit)).all()
        if not rows:
            return []
        session_ids = [r.session_id for r in rows]
        item_rows = sess.execute(
            select(WorkoutSessionItem.session_id, WorkoutSessionItem.status).where(
                WorkoutSessionItem.session_id.in_(session_ids),
                WorkoutSessionItem.deleted_utc.is_(None),
            )
        ).all()
        total_by_sid: dict[int, int] = {}
        done_by_sid: dict[int, int] = {}
        for sid, status in item_rows:
            total_by_sid[sid] = total_by_sid.get(sid, 0) + 1
            if status == "completed":
                done_by_sid[sid] = done_by_sid.get(sid, 0) + 1
        return [
            _serialize_session_summary(
                r,
                item_count=total_by_sid.get(r.session_id, 0),
                completed_item_count=done_by_sid.get(r.session_id, 0),
            )
            for r in rows
        ]


@router.post("/sessions", response_model=SessionDetailResponse)
def create_session(
    request: Request,
    body: SessionUpsertRequest,
    user: Annotated[str | None, Query()] = None,
) -> SessionDetailResponse:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        ws = WorkoutSession(
            user_id=uid,
            client_uuid=body.client_uuid or str(uuid.uuid4()),
            plan_id=body.plan_id,
            source_device_mac=body.source_device_mac,
            local_date=body.local_date,
            tz_offset_min=body.tz_offset_min,
            workout_type=body.workout_type,
            workout_subtype=body.workout_subtype,
            title=body.title,
            start_ts_utc=body.start_ts_utc,
            end_ts_utc=body.end_ts_utc,
            active_duration_sec=body.active_duration_sec,
            calories_burned=body.calories_burned,
            calories_source=body.calories_source,
            distance_m=body.distance_m,
            avg_speed_kmh=body.avg_speed_kmh,
            avg_incline_pct=body.avg_incline_pct,
            avg_hr_bpm=body.avg_hr_bpm,
            max_hr_bpm=body.max_hr_bpm,
            min_hr_bpm=body.min_hr_bpm,
            notes=body.notes,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(ws)
        sess.flush()

        for idx, it in enumerate(body.items):
            si = WorkoutSessionItem(
                user_id=uid,
                client_uuid=it.client_uuid or str(uuid.uuid4()),
                session_id=ws.session_id,
                exercise_id=it.exercise_id,
                plan_item_id=it.plan_item_id,
                item_type=it.item_type,
                status=it.status,
                planned_order=it.planned_order if it.planned_order else idx,
                execution_order=it.execution_order,
                started_ts_utc=it.started_ts_utc,
                completed_ts_utc=it.completed_ts_utc,
                duration_sec=it.duration_sec,
                distance_m=it.distance_m,
                calories_burned=it.calories_burned,
                avg_speed_kmh=it.avg_speed_kmh,
                avg_incline_pct=it.avg_incline_pct,
                avg_hr_bpm=it.avg_hr_bpm,
                max_hr_bpm=it.max_hr_bpm,
                notes=it.notes,
                created_utc=now_utc,
                updated_utc=now_utc,
            )
            sess.add(si)
            sess.flush()
            for st in it.sets:
                sess.add(
                    WorkoutSet(
                        user_id=uid,
                        client_uuid=st.client_uuid or str(uuid.uuid4()),
                        session_id=ws.session_id,
                        session_item_id=si.session_item_id,
                        exercise_id=it.exercise_id,
                        set_number=st.set_number,
                        set_type=st.set_type,
                        weight_kg=st.weight_kg,
                        reps=st.reps,
                        duration_sec=st.duration_sec,
                        rpe=st.rpe,
                        rest_sec=st.rest_sec,
                        completed_ts_utc=st.completed_ts_utc,
                        notes=st.notes,
                        created_utc=now_utc,
                        updated_utc=now_utc,
                    )
                )

        for sample in body.hr_samples:
            sess.add(
                WorkoutHrSample(
                    session_id=ws.session_id,
                    measured_ts_utc=sample.measured_ts_utc,
                    bpm=sample.bpm,
                    hr_zone=sample.hr_zone,
                )
            )
        sess.flush()
        return _build_session_detail(sess, ws)


@router.get("/sessions/{session_id}", response_model=SessionDetailResponse)
def get_session_detail(
    request: Request,
    session_id: int,
    user: Annotated[str | None, Query()] = None,
) -> SessionDetailResponse:
    repo = _get_repo(request)
    with repo.session() as sess:
        uid = _resolve_uid_or_404(sess, user)
        ws = sess.scalar(
            select(WorkoutSession).where(
                WorkoutSession.session_id == session_id,
                WorkoutSession.user_id == uid,
                WorkoutSession.deleted_utc.is_(None),
            )
        )
        if ws is None:
            raise HTTPException(status_code=404, detail="Workout session not found")
        return _build_session_detail(sess, ws)


@router.delete("/sessions/{session_id}")
def delete_session(
    request: Request,
    session_id: int,
    user: Annotated[str | None, Query()] = None,
) -> dict[str, str]:
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user)
        ws = sess.scalar(
            select(WorkoutSession).where(
                WorkoutSession.session_id == session_id,
                WorkoutSession.user_id == uid,
                WorkoutSession.deleted_utc.is_(None),
            )
        )
        if ws is None:
            raise HTTPException(status_code=404, detail="Workout session not found")
        ws.deleted_utc = now_utc
        ws.updated_utc = now_utc
        return {"status": "deleted"}


def _build_session_detail(sess: Session, ws: WorkoutSession) -> SessionDetailResponse:
    items = sess.scalars(
        select(WorkoutSessionItem)
        .where(
            WorkoutSessionItem.session_id == ws.session_id,
            WorkoutSessionItem.deleted_utc.is_(None),
        )
        .order_by(WorkoutSessionItem.planned_order.asc())
    ).all()
    all_sets = sess.scalars(
        select(WorkoutSet)
        .where(
            WorkoutSet.session_id == ws.session_id,
            WorkoutSet.deleted_utc.is_(None),
        )
        .order_by(WorkoutSet.set_number.asc())
    ).all()
    sets_by_item: dict[int, list[SessionSetResponse]] = {}
    for st in all_sets:
        sets_by_item.setdefault(st.session_item_id, []).append(
            SessionSetResponse(
                set_id=st.set_id,
                client_uuid=st.client_uuid,
                exercise_id=st.exercise_id,
                set_number=st.set_number,
                set_type=st.set_type,
                weight_kg=st.weight_kg,
                reps=st.reps,
                duration_sec=st.duration_sec,
                rpe=st.rpe,
                rest_sec=st.rest_sec,
                completed_ts_utc=st.completed_ts_utc,
                notes=st.notes,
            )
        )
    hr_rows = sess.scalars(
        select(WorkoutHrSample)
        .where(WorkoutHrSample.session_id == ws.session_id)
        .order_by(WorkoutHrSample.measured_ts_utc.asc())
    ).all()
    base = _serialize_session_summary(ws)
    return SessionDetailResponse(
        **base.model_dump(),
        items=[
            SessionItemResponse(
                session_item_id=it.session_item_id,
                client_uuid=it.client_uuid,
                exercise_id=it.exercise_id,
                plan_item_id=it.plan_item_id,
                item_type=it.item_type,
                status=it.status,
                planned_order=it.planned_order,
                execution_order=it.execution_order,
                started_ts_utc=it.started_ts_utc,
                completed_ts_utc=it.completed_ts_utc,
                duration_sec=it.duration_sec,
                distance_m=it.distance_m,
                calories_burned=it.calories_burned,
                avg_speed_kmh=it.avg_speed_kmh,
                avg_incline_pct=it.avg_incline_pct,
                avg_hr_bpm=it.avg_hr_bpm,
                max_hr_bpm=it.max_hr_bpm,
                notes=it.notes,
                sets=sets_by_item.get(it.session_item_id, []),
            )
            for it in items
        ],
        hr_samples=[
            HrSampleIn(
                measured_ts_utc=h.measured_ts_utc,
                bpm=h.bpm,
                hr_zone=h.hr_zone,
            )
            for h in hr_rows
        ],
    )

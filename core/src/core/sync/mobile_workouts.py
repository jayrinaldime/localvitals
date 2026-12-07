"""Bidirectional mobile sync models and handlers for the 8 workout tables."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    Device,
    WorkoutExercise,
    WorkoutHrSample,
    WorkoutPlan,
    WorkoutPlanItem,
    WorkoutSchedule,
    WorkoutSession,
    WorkoutSessionItem,
    WorkoutSet,
)


class _WorkoutSyncModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


def _validate_https_url(v: str | None) -> str | None:
    if v is None:
        return None
    cleaned = v.strip()
    if not cleaned:
        return None
    if not cleaned.lower().startswith("https://"):
        raise ValueError("demo_video_url must start with https://")
    return cleaned


class MobileWorkoutExerciseItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=200)
    muscle_group: str = Field(min_length=1, max_length=40)
    target_muscle: str | None = Field(default=None, max_length=64)
    equipment_type: str = Field(default="machine", min_length=1, max_length=40)
    weight_basis: Literal["total", "per_hand", "bodyweight"] = "total"
    machine_notes: str = ""
    form_cues: str = ""
    demo_video_url: str | None = Field(default=None, max_length=500)
    is_archived: bool = False
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None

    @field_validator("demo_video_url")
    @classmethod
    def _check_https(cls, v: str | None) -> str | None:
        return _validate_https_url(v)


class MobileWorkoutPlanItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=200)
    workout_type: Literal["cardio", "strength", "mixed"] = "strength"
    goal: Literal["strength", "hypertrophy", "fat_loss", "endurance", "general_fitness"] = (
        "general_fitness"
    )
    goal_description: str = ""
    source: Literal["manual", "ai_generated"] = "manual"
    is_active: bool = True
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWorkoutPlanEntryItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    plan_client_uuid: str = Field(min_length=8, max_length=36)
    exercise_client_uuid: str = Field(min_length=8, max_length=36)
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
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWorkoutScheduleItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    schedule_type: Literal["weekly", "date_override"] = "weekly"
    day_of_week: int | None = Field(default=None, ge=0, le=6)
    local_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    plan_client_uuid: str | None = None
    slot_order: int = 0
    is_active: bool = True
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWorkoutSessionItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    plan_client_uuid: str | None = None
    source_device_mac: str | None = Field(default=None, max_length=32)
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
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWorkoutSessionEntryItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    session_client_uuid: str = Field(min_length=8, max_length=36)
    exercise_client_uuid: str = Field(min_length=8, max_length=36)
    plan_item_client_uuid: str | None = None
    item_type: Literal["strength", "cardio", "timed"] = "strength"
    status: Literal["pending", "in_progress", "completed", "skipped"] = "pending"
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
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWorkoutSetItem(_WorkoutSyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    session_client_uuid: str = Field(min_length=8, max_length=36)
    session_item_client_uuid: str = Field(min_length=8, max_length=36)
    exercise_client_uuid: str = Field(min_length=8, max_length=36)
    set_number: int = Field(ge=1)
    set_type: Literal["warmup", "working", "drop", "failure"] = "working"
    weight_kg: float = Field(default=0.0, ge=0.0)
    reps: int | None = Field(default=None, gt=0)
    duration_sec: int | None = Field(default=None, gt=0)
    rpe: float | None = Field(default=None, ge=1.0, le=10.0)
    rest_sec: int | None = Field(default=None, ge=0)
    completed_ts_utc: int | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None

    @model_validator(mode="after")
    def _check_reps_or_duration(self) -> MobileWorkoutSetItem:
        if self.reps is None and self.duration_sec is None:
            raise ValueError("Either reps or duration_sec must be provided")
        return self


class MobileWorkoutHrSampleItem(_WorkoutSyncModel):
    session_client_uuid: str = Field(min_length=8, max_length=36)
    measured_ts_utc: int
    bpm: int = Field(ge=30, le=240)
    hr_zone: int | None = Field(default=None, ge=1, le=5)


@dataclass(slots=True)
class WorkoutPullBundle:
    workout_exercises: list[MobileWorkoutExerciseItem]
    workout_plans: list[MobileWorkoutPlanItem]
    workout_plan_items: list[MobileWorkoutPlanEntryItem]
    workout_schedule: list[MobileWorkoutScheduleItem]
    workout_sessions: list[MobileWorkoutSessionItem]
    workout_session_items: list[MobileWorkoutSessionEntryItem]
    workout_sets: list[MobileWorkoutSetItem]
    workout_hr_samples: list[MobileWorkoutHrSampleItem]


def _resolve_exercise_id(
    sess: Session, user_id: int, uuid_map: dict[str, int], client_uuid: str
) -> int | None:
    if client_uuid in uuid_map:
        return uuid_map[client_uuid]
    row_id = sess.execute(
        select(WorkoutExercise.exercise_id).where(
            WorkoutExercise.user_id == user_id,
            WorkoutExercise.client_uuid == client_uuid,
        )
    ).scalar_one_or_none()
    if row_id is not None:
        uuid_map[client_uuid] = int(row_id)
    return int(row_id) if row_id is not None else None


def _resolve_plan_id(
    sess: Session, user_id: int, uuid_map: dict[str, int], client_uuid: str | None
) -> int | None:
    if not client_uuid:
        return None
    if client_uuid in uuid_map:
        return uuid_map[client_uuid]
    row_id = sess.execute(
        select(WorkoutPlan.plan_id).where(
            WorkoutPlan.user_id == user_id,
            WorkoutPlan.client_uuid == client_uuid,
        )
    ).scalar_one_or_none()
    if row_id is not None:
        uuid_map[client_uuid] = int(row_id)
    return int(row_id) if row_id is not None else None


def _resolve_plan_item_id(
    sess: Session, user_id: int, uuid_map: dict[str, int], client_uuid: str | None
) -> int | None:
    if not client_uuid:
        return None
    if client_uuid in uuid_map:
        return uuid_map[client_uuid]
    row_id = sess.execute(
        select(WorkoutPlanItem.plan_item_id).where(
            WorkoutPlanItem.user_id == user_id,
            WorkoutPlanItem.client_uuid == client_uuid,
        )
    ).scalar_one_or_none()
    if row_id is not None:
        uuid_map[client_uuid] = int(row_id)
    return int(row_id) if row_id is not None else None


def _resolve_session_id(
    sess: Session, user_id: int, uuid_map: dict[str, int], client_uuid: str
) -> int | None:
    if client_uuid in uuid_map:
        return uuid_map[client_uuid]
    row_id = sess.execute(
        select(WorkoutSession.session_id).where(
            WorkoutSession.user_id == user_id,
            WorkoutSession.client_uuid == client_uuid,
        )
    ).scalar_one_or_none()
    if row_id is not None:
        uuid_map[client_uuid] = int(row_id)
    return int(row_id) if row_id is not None else None


def _resolve_session_item_id(
    sess: Session, user_id: int, uuid_map: dict[str, int], client_uuid: str
) -> int | None:
    if client_uuid in uuid_map:
        return uuid_map[client_uuid]
    row_id = sess.execute(
        select(WorkoutSessionItem.session_item_id).where(
            WorkoutSessionItem.user_id == user_id,
            WorkoutSessionItem.client_uuid == client_uuid,
        )
    ).scalar_one_or_none()
    if row_id is not None:
        uuid_map[client_uuid] = int(row_id)
    return int(row_id) if row_id is not None else None


def apply_workout_push(
    sess: Session,
    user_id: int,
    payload: Any,
    accepted: dict[str, int],
) -> int:
    """Apply workout push items in strict dependency order; return conflicts resolved."""
    conflicts = 0
    ex_map: dict[str, int] = {}
    plan_map: dict[str, int] = {}
    plan_item_map: dict[str, int] = {}
    session_map: dict[str, int] = {}
    session_item_map: dict[str, int] = {}

    # 1. workout_exercises
    for item in payload.workout_exercises:
        existing = sess.execute(
            select(WorkoutExercise).where(
                WorkoutExercise.user_id == user_id,
                WorkoutExercise.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing is None:
            row = WorkoutExercise(
                user_id=user_id,
                client_uuid=item.client_uuid,
                name=item.name.strip(),
                muscle_group=item.muscle_group.strip(),
                target_muscle=item.target_muscle,
                equipment_type=item.equipment_type.strip(),
                weight_basis=item.weight_basis,
                machine_notes=item.machine_notes,
                form_cues=item.form_cues,
                demo_video_url=item.demo_video_url,
                is_archived=1 if item.is_archived else 0,
                created_utc=item.created_utc,
                updated_utc=item.updated_utc,
                deleted_utc=item.deleted_utc,
            )
            sess.add(row)
            sess.flush()
            ex_map[item.client_uuid] = row.exercise_id
            accepted["workout_exercises"] += 1
        else:
            ex_map[item.client_uuid] = existing.exercise_id
            if item.updated_utc >= existing.updated_utc:
                existing.name = item.name.strip()
                existing.muscle_group = item.muscle_group.strip()
                existing.target_muscle = item.target_muscle
                existing.equipment_type = item.equipment_type.strip()
                existing.weight_basis = item.weight_basis
                existing.machine_notes = item.machine_notes
                existing.form_cues = item.form_cues
                existing.demo_video_url = item.demo_video_url
                existing.is_archived = 1 if item.is_archived else 0
                existing.updated_utc = item.updated_utc
                existing.deleted_utc = item.deleted_utc
                accepted["workout_exercises"] += 1
            else:
                conflicts += 1

    # 2. workout_plans
    for item in payload.workout_plans:
        existing_p = sess.execute(
            select(WorkoutPlan).where(
                WorkoutPlan.user_id == user_id,
                WorkoutPlan.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_p is None:
            row_p = WorkoutPlan(
                user_id=user_id,
                client_uuid=item.client_uuid,
                name=item.name.strip(),
                workout_type=item.workout_type,
                goal=item.goal,
                goal_description=item.goal_description,
                source=item.source,
                is_active=1 if item.is_active else 0,
                notes=item.notes,
                created_utc=item.created_utc,
                updated_utc=item.updated_utc,
                deleted_utc=item.deleted_utc,
            )
            sess.add(row_p)
            sess.flush()
            plan_map[item.client_uuid] = row_p.plan_id
            accepted["workout_plans"] += 1
        else:
            plan_map[item.client_uuid] = existing_p.plan_id
            if item.updated_utc >= existing_p.updated_utc:
                existing_p.name = item.name.strip()
                existing_p.workout_type = item.workout_type
                existing_p.goal = item.goal
                existing_p.goal_description = item.goal_description
                existing_p.source = item.source
                existing_p.is_active = 1 if item.is_active else 0
                existing_p.notes = item.notes
                existing_p.updated_utc = item.updated_utc
                existing_p.deleted_utc = item.deleted_utc
                accepted["workout_plans"] += 1
            else:
                conflicts += 1

    # 3. workout_plan_items
    for item in payload.workout_plan_items:
        plan_id = _resolve_plan_id(sess, user_id, plan_map, item.plan_client_uuid)
        ex_id = _resolve_exercise_id(sess, user_id, ex_map, item.exercise_client_uuid)
        if plan_id is None or ex_id is None:
            continue
        existing_pi = sess.execute(
            select(WorkoutPlanItem).where(
                WorkoutPlanItem.user_id == user_id,
                WorkoutPlanItem.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_pi is None:
            row_pi = WorkoutPlanItem(
                user_id=user_id,
                client_uuid=item.client_uuid,
                plan_id=plan_id,
                exercise_id=ex_id,
                exercise_order=item.exercise_order,
                purpose=item.purpose,
                target_sets=item.target_sets,
                target_reps_min=item.target_reps_min,
                target_reps_max=item.target_reps_max,
                target_weight_kg=item.target_weight_kg,
                rest_sec=item.rest_sec,
                target_duration_sec=item.target_duration_sec,
                target_distance_m=item.target_distance_m,
                target_hr_zone=item.target_hr_zone,
                notes=item.notes,
                created_utc=item.created_utc,
                updated_utc=item.updated_utc,
                deleted_utc=item.deleted_utc,
            )
            sess.add(row_pi)
            sess.flush()
            plan_item_map[item.client_uuid] = row_pi.plan_item_id
            accepted["workout_plan_items"] += 1
        else:
            plan_item_map[item.client_uuid] = existing_pi.plan_item_id
            if item.updated_utc >= existing_pi.updated_utc:
                existing_pi.plan_id = plan_id
                existing_pi.exercise_id = ex_id
                existing_pi.exercise_order = item.exercise_order
                existing_pi.purpose = item.purpose
                existing_pi.target_sets = item.target_sets
                existing_pi.target_reps_min = item.target_reps_min
                existing_pi.target_reps_max = item.target_reps_max
                existing_pi.target_weight_kg = item.target_weight_kg
                existing_pi.rest_sec = item.rest_sec
                existing_pi.target_duration_sec = item.target_duration_sec
                existing_pi.target_distance_m = item.target_distance_m
                existing_pi.target_hr_zone = item.target_hr_zone
                existing_pi.notes = item.notes
                existing_pi.updated_utc = item.updated_utc
                existing_pi.deleted_utc = item.deleted_utc
                accepted["workout_plan_items"] += 1
            else:
                conflicts += 1

    # 4. workout_schedule
    for item in payload.workout_schedule:
        plan_id = _resolve_plan_id(sess, user_id, plan_map, item.plan_client_uuid)
        existing_sc = sess.execute(
            select(WorkoutSchedule).where(
                WorkoutSchedule.user_id == user_id,
                WorkoutSchedule.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_sc is None:
            sess.add(
                WorkoutSchedule(
                    user_id=user_id,
                    client_uuid=item.client_uuid,
                    schedule_type=item.schedule_type,
                    day_of_week=item.day_of_week,
                    local_date=item.local_date,
                    plan_id=plan_id,
                    slot_order=item.slot_order,
                    is_active=1 if item.is_active else 0,
                    notes=item.notes,
                    created_utc=item.created_utc,
                    updated_utc=item.updated_utc,
                    deleted_utc=item.deleted_utc,
                )
            )
            accepted["workout_schedule"] += 1
        elif item.updated_utc >= existing_sc.updated_utc:
            existing_sc.schedule_type = item.schedule_type
            existing_sc.day_of_week = item.day_of_week
            existing_sc.local_date = item.local_date
            existing_sc.plan_id = plan_id
            existing_sc.slot_order = item.slot_order
            existing_sc.is_active = 1 if item.is_active else 0
            existing_sc.notes = item.notes
            existing_sc.updated_utc = item.updated_utc
            existing_sc.deleted_utc = item.deleted_utc
            accepted["workout_schedule"] += 1
        else:
            conflicts += 1

    # 5. workout_sessions
    known_macs = set(sess.scalars(select(Device.device_mac)).all())
    for item in payload.workout_sessions:
        plan_id = _resolve_plan_id(sess, user_id, plan_map, item.plan_client_uuid)
        mac = item.source_device_mac if item.source_device_mac in known_macs else None
        existing_s = sess.execute(
            select(WorkoutSession).where(
                WorkoutSession.user_id == user_id,
                WorkoutSession.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_s is None:
            row_s = WorkoutSession(
                user_id=user_id,
                client_uuid=item.client_uuid,
                plan_id=plan_id,
                source_device_mac=mac,
                local_date=item.local_date,
                tz_offset_min=item.tz_offset_min,
                workout_type=item.workout_type,
                workout_subtype=item.workout_subtype,
                title=item.title,
                start_ts_utc=item.start_ts_utc,
                end_ts_utc=item.end_ts_utc,
                active_duration_sec=item.active_duration_sec,
                calories_burned=item.calories_burned,
                calories_source=item.calories_source,
                distance_m=item.distance_m,
                avg_speed_kmh=item.avg_speed_kmh,
                avg_incline_pct=item.avg_incline_pct,
                avg_hr_bpm=item.avg_hr_bpm,
                max_hr_bpm=item.max_hr_bpm,
                min_hr_bpm=item.min_hr_bpm,
                notes=item.notes,
                created_utc=item.created_utc,
                updated_utc=item.updated_utc,
                deleted_utc=item.deleted_utc,
            )
            sess.add(row_s)
            sess.flush()
            session_map[item.client_uuid] = row_s.session_id
            accepted["workout_sessions"] += 1
        else:
            session_map[item.client_uuid] = existing_s.session_id
            if item.updated_utc >= existing_s.updated_utc:
                existing_s.plan_id = plan_id
                existing_s.source_device_mac = mac
                existing_s.local_date = item.local_date
                existing_s.tz_offset_min = item.tz_offset_min
                existing_s.workout_type = item.workout_type
                existing_s.workout_subtype = item.workout_subtype
                existing_s.title = item.title
                existing_s.start_ts_utc = item.start_ts_utc
                existing_s.end_ts_utc = item.end_ts_utc
                existing_s.active_duration_sec = item.active_duration_sec
                existing_s.calories_burned = item.calories_burned
                existing_s.calories_source = item.calories_source
                existing_s.distance_m = item.distance_m
                existing_s.avg_speed_kmh = item.avg_speed_kmh
                existing_s.avg_incline_pct = item.avg_incline_pct
                existing_s.avg_hr_bpm = item.avg_hr_bpm
                existing_s.max_hr_bpm = item.max_hr_bpm
                existing_s.min_hr_bpm = item.min_hr_bpm
                existing_s.notes = item.notes
                existing_s.updated_utc = item.updated_utc
                existing_s.deleted_utc = item.deleted_utc
                accepted["workout_sessions"] += 1
            else:
                conflicts += 1

    # 6. workout_session_items
    for item in payload.workout_session_items:
        sess_id = _resolve_session_id(sess, user_id, session_map, item.session_client_uuid)
        ex_id = _resolve_exercise_id(sess, user_id, ex_map, item.exercise_client_uuid)
        if sess_id is None or ex_id is None:
            continue
        pi_id = _resolve_plan_item_id(sess, user_id, plan_item_map, item.plan_item_client_uuid)
        existing_si = sess.execute(
            select(WorkoutSessionItem).where(
                WorkoutSessionItem.user_id == user_id,
                WorkoutSessionItem.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_si is None:
            row_si = WorkoutSessionItem(
                user_id=user_id,
                client_uuid=item.client_uuid,
                session_id=sess_id,
                exercise_id=ex_id,
                plan_item_id=pi_id,
                item_type=item.item_type,
                status=item.status,
                planned_order=item.planned_order,
                execution_order=item.execution_order,
                started_ts_utc=item.started_ts_utc,
                completed_ts_utc=item.completed_ts_utc,
                duration_sec=item.duration_sec,
                distance_m=item.distance_m,
                calories_burned=item.calories_burned,
                avg_speed_kmh=item.avg_speed_kmh,
                avg_incline_pct=item.avg_incline_pct,
                avg_hr_bpm=item.avg_hr_bpm,
                max_hr_bpm=item.max_hr_bpm,
                notes=item.notes,
                created_utc=item.created_utc,
                updated_utc=item.updated_utc,
                deleted_utc=item.deleted_utc,
            )
            sess.add(row_si)
            sess.flush()
            session_item_map[item.client_uuid] = row_si.session_item_id
            accepted["workout_session_items"] += 1
        else:
            session_item_map[item.client_uuid] = existing_si.session_item_id
            if item.updated_utc >= existing_si.updated_utc:
                existing_si.session_id = sess_id
                existing_si.exercise_id = ex_id
                existing_si.plan_item_id = pi_id
                existing_si.item_type = item.item_type
                existing_si.status = item.status
                existing_si.planned_order = item.planned_order
                existing_si.execution_order = item.execution_order
                existing_si.started_ts_utc = item.started_ts_utc
                existing_si.completed_ts_utc = item.completed_ts_utc
                existing_si.duration_sec = item.duration_sec
                existing_si.distance_m = item.distance_m
                existing_si.calories_burned = item.calories_burned
                existing_si.avg_speed_kmh = item.avg_speed_kmh
                existing_si.avg_incline_pct = item.avg_incline_pct
                existing_si.avg_hr_bpm = item.avg_hr_bpm
                existing_si.max_hr_bpm = item.max_hr_bpm
                existing_si.notes = item.notes
                existing_si.updated_utc = item.updated_utc
                existing_si.deleted_utc = item.deleted_utc
                accepted["workout_session_items"] += 1
            else:
                conflicts += 1

    # 7. workout_sets
    for item in payload.workout_sets:
        sess_id = _resolve_session_id(sess, user_id, session_map, item.session_client_uuid)
        si_id = _resolve_session_item_id(
            sess, user_id, session_item_map, item.session_item_client_uuid
        )
        ex_id = _resolve_exercise_id(sess, user_id, ex_map, item.exercise_client_uuid)
        if sess_id is None or si_id is None or ex_id is None:
            continue
        existing_set = sess.execute(
            select(WorkoutSet).where(
                WorkoutSet.user_id == user_id,
                WorkoutSet.client_uuid == item.client_uuid,
            )
        ).scalar_one_or_none()
        if existing_set is None:
            sess.add(
                WorkoutSet(
                    user_id=user_id,
                    client_uuid=item.client_uuid,
                    session_id=sess_id,
                    session_item_id=si_id,
                    exercise_id=ex_id,
                    set_number=item.set_number,
                    set_type=item.set_type,
                    weight_kg=item.weight_kg,
                    reps=item.reps,
                    duration_sec=item.duration_sec,
                    rpe=item.rpe,
                    rest_sec=item.rest_sec,
                    completed_ts_utc=item.completed_ts_utc,
                    notes=item.notes,
                    created_utc=item.created_utc,
                    updated_utc=item.updated_utc,
                    deleted_utc=item.deleted_utc,
                )
            )
            accepted["workout_sets"] += 1
        elif item.updated_utc >= existing_set.updated_utc:
            existing_set.session_id = sess_id
            existing_set.session_item_id = si_id
            existing_set.exercise_id = ex_id
            existing_set.set_number = item.set_number
            existing_set.set_type = item.set_type
            existing_set.weight_kg = item.weight_kg
            existing_set.reps = item.reps
            existing_set.duration_sec = item.duration_sec
            existing_set.rpe = item.rpe
            existing_set.rest_sec = item.rest_sec
            existing_set.completed_ts_utc = item.completed_ts_utc
            existing_set.notes = item.notes
            existing_set.updated_utc = item.updated_utc
            existing_set.deleted_utc = item.deleted_utc
            accepted["workout_sets"] += 1
        else:
            conflicts += 1

    # 8. workout_hr_samples (batched, idempotent ignore on duplicate (session_id, measured_ts_utc))
    if payload.workout_hr_samples:
        by_session: dict[int, list[MobileWorkoutHrSampleItem]] = {}
        for sample in payload.workout_hr_samples:
            sess_id = _resolve_session_id(sess, user_id, session_map, sample.session_client_uuid)
            if sess_id is None:
                continue
            by_session.setdefault(sess_id, []).append(sample)

        for sess_id, samples in by_session.items():
            existing_ts = set(
                sess.scalars(
                    select(WorkoutHrSample.measured_ts_utc).where(
                        WorkoutHrSample.session_id == sess_id
                    )
                ).all()
            )
            seen_in_batch: set[int] = set()
            for sample in samples:
                if sample.measured_ts_utc in existing_ts or sample.measured_ts_utc in seen_in_batch:
                    continue
                seen_in_batch.add(sample.measured_ts_utc)
                sess.add(
                    WorkoutHrSample(
                        session_id=sess_id,
                        measured_ts_utc=sample.measured_ts_utc,
                        bpm=sample.bpm,
                        hr_zone=sample.hr_zone,
                    )
                )
                accepted["workout_hr_samples"] += 1

    return conflicts


def collect_workout_pull(
    session: Session,
    user_id: int,
    since_utc: int,
    cutoff_date: str,
) -> WorkoutPullBundle:
    """Collect updated workout records for mobile pull, resolving FK IDs to client_uuids."""
    ex_id_to_uuid = {
        int(eid): str(cu)
        for eid, cu in session.execute(
            select(WorkoutExercise.exercise_id, WorkoutExercise.client_uuid).where(
                WorkoutExercise.user_id == user_id,
                WorkoutExercise.client_uuid.is_not(None),
            )
        ).all()
    }
    plan_id_to_uuid = {
        int(pid): str(cu)
        for pid, cu in session.execute(
            select(WorkoutPlan.plan_id, WorkoutPlan.client_uuid).where(
                WorkoutPlan.user_id == user_id,
                WorkoutPlan.client_uuid.is_not(None),
            )
        ).all()
    }
    plan_item_id_to_uuid = {
        int(piid): str(cu)
        for piid, cu in session.execute(
            select(WorkoutPlanItem.plan_item_id, WorkoutPlanItem.client_uuid).where(
                WorkoutPlanItem.user_id == user_id,
                WorkoutPlanItem.client_uuid.is_not(None),
            )
        ).all()
    }
    sess_id_to_uuid = {
        int(sid): str(cu)
        for sid, cu in session.execute(
            select(WorkoutSession.session_id, WorkoutSession.client_uuid).where(
                WorkoutSession.user_id == user_id,
                WorkoutSession.client_uuid.is_not(None),
            )
        ).all()
    }
    si_id_to_uuid = {
        int(siid): str(cu)
        for siid, cu in session.execute(
            select(WorkoutSessionItem.session_item_id, WorkoutSessionItem.client_uuid).where(
                WorkoutSessionItem.user_id == user_id,
                WorkoutSessionItem.client_uuid.is_not(None),
            )
        ).all()
    }

    ex_rows = session.scalars(
        select(WorkoutExercise).where(
            WorkoutExercise.user_id == user_id,
            WorkoutExercise.updated_utc > since_utc,
            WorkoutExercise.client_uuid.is_not(None),
        )
    ).all()
    exercises_pull = [
        MobileWorkoutExerciseItem(
            client_uuid=r.client_uuid or "",
            name=r.name,
            muscle_group=r.muscle_group,
            target_muscle=r.target_muscle,
            equipment_type=r.equipment_type,
            weight_basis=r.weight_basis,  # type: ignore[arg-type]
            machine_notes=r.machine_notes,
            form_cues=r.form_cues,
            demo_video_url=r.demo_video_url,
            is_archived=bool(r.is_archived),
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in ex_rows
    ]

    plan_rows = session.scalars(
        select(WorkoutPlan).where(
            WorkoutPlan.user_id == user_id,
            WorkoutPlan.updated_utc > since_utc,
            WorkoutPlan.client_uuid.is_not(None),
        )
    ).all()
    plans_pull = [
        MobileWorkoutPlanItem(
            client_uuid=r.client_uuid or "",
            name=r.name,
            workout_type=r.workout_type,  # type: ignore[arg-type]
            goal=r.goal,  # type: ignore[arg-type]
            goal_description=r.goal_description,
            source=r.source,  # type: ignore[arg-type]
            is_active=bool(r.is_active),
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in plan_rows
    ]

    plan_item_rows = session.scalars(
        select(WorkoutPlanItem).where(
            WorkoutPlanItem.user_id == user_id,
            WorkoutPlanItem.updated_utc > since_utc,
            WorkoutPlanItem.client_uuid.is_not(None),
        )
    ).all()
    plan_items_pull = [
        MobileWorkoutPlanEntryItem(
            client_uuid=r.client_uuid or "",
            plan_client_uuid=plan_id_to_uuid[r.plan_id],
            exercise_client_uuid=ex_id_to_uuid[r.exercise_id],
            exercise_order=r.exercise_order,
            purpose=r.purpose,
            target_sets=r.target_sets,
            target_reps_min=r.target_reps_min,
            target_reps_max=r.target_reps_max,
            target_weight_kg=r.target_weight_kg,
            rest_sec=r.rest_sec,
            target_duration_sec=r.target_duration_sec,
            target_distance_m=r.target_distance_m,
            target_hr_zone=r.target_hr_zone,
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in plan_item_rows
        if r.plan_id in plan_id_to_uuid and r.exercise_id in ex_id_to_uuid
    ]

    sched_rows = session.scalars(
        select(WorkoutSchedule).where(
            WorkoutSchedule.user_id == user_id,
            WorkoutSchedule.updated_utc > since_utc,
            WorkoutSchedule.client_uuid.is_not(None),
        )
    ).all()
    schedule_pull = [
        MobileWorkoutScheduleItem(
            client_uuid=r.client_uuid or "",
            schedule_type=r.schedule_type,  # type: ignore[arg-type]
            day_of_week=r.day_of_week,
            local_date=r.local_date,
            plan_client_uuid=plan_id_to_uuid.get(r.plan_id) if r.plan_id is not None else None,
            slot_order=r.slot_order,
            is_active=bool(r.is_active),
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in sched_rows
    ]

    sess_rows = session.scalars(
        select(WorkoutSession).where(
            WorkoutSession.user_id == user_id,
            WorkoutSession.updated_utc > since_utc,
            WorkoutSession.local_date >= cutoff_date,
            WorkoutSession.client_uuid.is_not(None),
        )
    ).all()
    sessions_pull = [
        MobileWorkoutSessionItem(
            client_uuid=r.client_uuid or "",
            plan_client_uuid=plan_id_to_uuid.get(r.plan_id) if r.plan_id is not None else None,
            source_device_mac=r.source_device_mac,
            local_date=r.local_date,
            tz_offset_min=r.tz_offset_min,
            workout_type=r.workout_type,  # type: ignore[arg-type]
            workout_subtype=r.workout_subtype,
            title=r.title,
            start_ts_utc=r.start_ts_utc,
            end_ts_utc=r.end_ts_utc,
            active_duration_sec=r.active_duration_sec,
            calories_burned=r.calories_burned,
            calories_source=r.calories_source,  # type: ignore[arg-type]
            distance_m=r.distance_m,
            avg_speed_kmh=r.avg_speed_kmh,
            avg_incline_pct=r.avg_incline_pct,
            avg_hr_bpm=r.avg_hr_bpm,
            max_hr_bpm=r.max_hr_bpm,
            min_hr_bpm=r.min_hr_bpm,
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in sess_rows
    ]

    si_rows = session.scalars(
        select(WorkoutSessionItem).where(
            WorkoutSessionItem.user_id == user_id,
            WorkoutSessionItem.updated_utc > since_utc,
            WorkoutSessionItem.client_uuid.is_not(None),
        )
    ).all()
    session_items_pull = [
        MobileWorkoutSessionEntryItem(
            client_uuid=r.client_uuid or "",
            session_client_uuid=sess_id_to_uuid[r.session_id],
            exercise_client_uuid=ex_id_to_uuid[r.exercise_id],
            plan_item_client_uuid=(
                plan_item_id_to_uuid.get(r.plan_item_id) if r.plan_item_id is not None else None
            ),
            item_type=r.item_type,  # type: ignore[arg-type]
            status=r.status,  # type: ignore[arg-type]
            planned_order=r.planned_order,
            execution_order=r.execution_order,
            started_ts_utc=r.started_ts_utc,
            completed_ts_utc=r.completed_ts_utc,
            duration_sec=r.duration_sec,
            distance_m=r.distance_m,
            calories_burned=r.calories_burned,
            avg_speed_kmh=r.avg_speed_kmh,
            avg_incline_pct=r.avg_incline_pct,
            avg_hr_bpm=r.avg_hr_bpm,
            max_hr_bpm=r.max_hr_bpm,
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in si_rows
        if r.session_id in sess_id_to_uuid and r.exercise_id in ex_id_to_uuid
    ]

    set_rows = session.scalars(
        select(WorkoutSet).where(
            WorkoutSet.user_id == user_id,
            WorkoutSet.updated_utc > since_utc,
            WorkoutSet.client_uuid.is_not(None),
        )
    ).all()
    sets_pull = [
        MobileWorkoutSetItem(
            client_uuid=r.client_uuid or "",
            session_client_uuid=sess_id_to_uuid[r.session_id],
            session_item_client_uuid=si_id_to_uuid[r.session_item_id],
            exercise_client_uuid=ex_id_to_uuid[r.exercise_id],
            set_number=r.set_number,
            set_type=r.set_type,  # type: ignore[arg-type]
            weight_kg=r.weight_kg,
            reps=r.reps,
            duration_sec=r.duration_sec,
            rpe=r.rpe,
            rest_sec=r.rest_sec,
            completed_ts_utc=r.completed_ts_utc,
            notes=r.notes,
            created_utc=r.created_utc,
            updated_utc=r.updated_utc,
            deleted_utc=r.deleted_utc,
        )
        for r in set_rows
        if (
            r.session_id in sess_id_to_uuid
            and r.session_item_id in si_id_to_uuid
            and r.exercise_id in ex_id_to_uuid
        )
    ]

    pulled_session_ids = [r.session_id for r in sess_rows if r.deleted_utc is None]
    hr_samples_pull: list[MobileWorkoutHrSampleItem] = []
    if pulled_session_ids:
        hr_rows = session.scalars(
            select(WorkoutHrSample)
            .where(WorkoutHrSample.session_id.in_(pulled_session_ids))
            .order_by(WorkoutHrSample.session_id.asc(), WorkoutHrSample.measured_ts_utc.asc())
        ).all()
        hr_samples_pull = [
            MobileWorkoutHrSampleItem(
                session_client_uuid=sess_id_to_uuid[r.session_id],
                measured_ts_utc=r.measured_ts_utc,
                bpm=r.bpm,
                hr_zone=r.hr_zone,
            )
            for r in hr_rows
            if r.session_id in sess_id_to_uuid
        ]

    return WorkoutPullBundle(
        workout_exercises=exercises_pull,
        workout_plans=plans_pull,
        workout_plan_items=plan_items_pull,
        workout_schedule=schedule_pull,
        workout_sessions=sessions_pull,
        workout_session_items=session_items_pull,
        workout_sets=sets_pull,
        workout_hr_samples=hr_samples_pull,
    )

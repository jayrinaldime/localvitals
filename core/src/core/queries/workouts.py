"""Read-only workout analytics, PR/volume calculations, calorie reconciliation, and starter seed."""

from __future__ import annotations

import datetime as dt
import uuid
from collections import defaultdict
from typing import Literal

from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    Activity15m,
    User,
    WorkoutExercise,
    WorkoutPlanItem,
    WorkoutSession,
    WorkoutSessionItem,
    WorkoutSet,
)

WeightBasis = Literal["total", "per_hand", "bodyweight"]
WorkoutType = Literal["cardio", "strength", "mixed"]
WorkoutGoal = Literal["strength", "hypertrophy", "fat_loss", "endurance", "general_fitness"]

_SEED_NAMESPACE = uuid.UUID("c7f9b2a1-4e6d-4b8c-9f1a-2d3e4f5a6b7c")

BEGINNER_EXERCISE_CATALOG: list[dict[str, str]] = [
    # Chest
    {
        "name": "Chest Press Machine",
        "muscle_group": "chest",
        "target_muscle": "mid_chest",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Adjust seat so handles align with mid-chest.",
        "form_cues": "Keep shoulder blades pinned back; press smoothly without locking elbows.",
    },
    {
        "name": "Incline Chest Press Machine",
        "muscle_group": "chest",
        "target_muscle": "upper_chest",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Set seat slightly lower so handles press upward at ~30 deg.",
        "form_cues": "Control the eccentric for 2 seconds; avoid shrugging shoulders.",
    },
    {
        "name": "Pec Deck Fly",
        "muscle_group": "chest",
        "target_muscle": "inner_chest",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Set arm stops to comfortable stretch; elbows slightly bent.",
        "form_cues": "Squeeze chest at the center; keep elbows at shoulder height.",
    },
    # Back
    {
        "name": "Lat Pulldown",
        "muscle_group": "back",
        "target_muscle": "lats",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "Lock thigh pad snug against legs.",
        "form_cues": "Pull elbows down toward hips; touch bar to upper chest.",
    },
    {
        "name": "Seated Cable Row",
        "muscle_group": "back",
        "target_muscle": "mid_back",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "Keep knees slightly bent on footplate.",
        "form_cues": (
            "Drive elbows back and squeeze shoulder blades together; avoid swinging torso."
        ),
    },
    {
        "name": "Assisted Pull-Up Machine",
        "muscle_group": "back",
        "target_muscle": "lats",
        "equipment_type": "machine",
        "weight_basis": "bodyweight",
        "machine_notes": "More counterweight = easier; record counterweight in notes if desired.",
        "form_cues": "Full hang at bottom; pull chin over bar with controlled tempo.",
    },
    {
        "name": "Back Extension",
        "muscle_group": "back",
        "target_muscle": "lower_back",
        "equipment_type": "bodyweight",
        "weight_basis": "bodyweight",
        "machine_notes": "Set hip pad just below hip crease.",
        "form_cues": "Hinge at hips with neutral spine; stop at straight body line.",
    },
    # Shoulders
    {
        "name": "Shoulder Press Machine",
        "muscle_group": "shoulders",
        "target_muscle": "front_delts",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Align handles with ear level at start.",
        "form_cues": "Brace core; press overhead without arching lower back.",
    },
    {
        "name": "Dumbbell Lateral Raise",
        "muscle_group": "shoulders",
        "target_muscle": "side_delts",
        "equipment_type": "dumbbell",
        "weight_basis": "per_hand",
        "machine_notes": "Enter weight of a single dumbbell.",
        "form_cues": "Raise arms to shoulder height with soft elbow bend; control descent.",
    },
    {
        "name": "Cable Face Pull",
        "muscle_group": "shoulders",
        "target_muscle": "rear_delts",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "Set pulley at upper-chest to eye height with rope attachment.",
        "form_cues": "Pull rope toward forehead while externally rotating thumbs back.",
    },
    # Arms
    {
        "name": "Dumbbell Bicep Curl",
        "muscle_group": "biceps",
        "target_muscle": "biceps_brachii",
        "equipment_type": "dumbbell",
        "weight_basis": "per_hand",
        "machine_notes": "Enter weight of a single dumbbell.",
        "form_cues": "Keep elbows tucked at sides; avoid swinging shoulders.",
    },
    {
        "name": "Cable Bicep Curl",
        "muscle_group": "biceps",
        "target_muscle": "biceps_brachii",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "Low pulley with straight or EZ bar.",
        "form_cues": "Constant tension at bottom; squeeze at top.",
    },
    {
        "name": "Cable Tricep Pushdown",
        "muscle_group": "triceps",
        "target_muscle": "triceps_lateral",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "High pulley with rope or V-bar.",
        "form_cues": "Pin elbows to ribs; extend fully at bottom.",
    },
    {
        "name": "Overhead Cable Tricep Extension",
        "muscle_group": "triceps",
        "target_muscle": "triceps_long_head",
        "equipment_type": "cable",
        "weight_basis": "total",
        "machine_notes": "Mid/low pulley with rope.",
        "form_cues": "Keep elbows pointing forward; stretch triceps behind head.",
    },
    # Legs
    {
        "name": "Leg Press",
        "muscle_group": "quads",
        "target_muscle": "quadriceps",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Place feet shoulder-width apart mid-sled.",
        "form_cues": (
            "Lower until knees reach ~90 deg without lifting lower back; do not lock knees."
        ),
    },
    {
        "name": "Leg Extension",
        "muscle_group": "quads",
        "target_muscle": "quadriceps",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Align knee joint with machine pivot; pad above ankles.",
        "form_cues": "Pause 1 second at top contraction; lower slowly.",
    },
    {
        "name": "Seated Leg Curl",
        "muscle_group": "hamstrings",
        "target_muscle": "hamstrings",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Lock lap pad firmly; ankle pad just above heels.",
        "form_cues": "Curl heels under seat with controlled return.",
    },
    {
        "name": "Lying Leg Curl",
        "muscle_group": "hamstrings",
        "target_muscle": "hamstrings",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Align knees just off the edge of the bench.",
        "form_cues": "Keep hips pressed into pad throughout the curl.",
    },
    {
        "name": "Goblet Squat",
        "muscle_group": "quads",
        "target_muscle": "quadriceps_glutes",
        "equipment_type": "dumbbell",
        "weight_basis": "total",
        "machine_notes": "Hold one dumbbell vertically against chest.",
        "form_cues": "Sit hips between knees; keep chest tall and heels flat.",
    },
    {
        "name": "Hip Abductor Machine",
        "muscle_group": "glutes",
        "target_muscle": "glute_medius",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Pads on outer knees.",
        "form_cues": "Push knees outward smoothly; pause at peak contraction.",
    },
    {
        "name": "Standing Calf Raise",
        "muscle_group": "calves",
        "target_muscle": "gastrocnemius",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Balls of feet on platform edge.",
        "form_cues": "Full stretch at bottom; pause 1 second on tiptoes.",
    },
    # Core
    {
        "name": "Ab Crunch Machine",
        "muscle_group": "core",
        "target_muscle": "rectus_abdominis",
        "equipment_type": "machine",
        "weight_basis": "total",
        "machine_notes": "Adjust seat so chest pad sits below collarbones.",
        "form_cues": "Curl ribs toward pelvis rather than pulling with arms.",
    },
    {
        "name": "Plank",
        "muscle_group": "core",
        "target_muscle": "transverse_abdominis",
        "equipment_type": "bodyweight",
        "weight_basis": "bodyweight",
        "machine_notes": "Timed hold (seconds).",
        "form_cues": "Squeeze glutes and brace abs; keep body in a straight line.",
    },
    # Cardio
    {
        "name": "Treadmill",
        "muscle_group": "cardio",
        "target_muscle": "aerobic_system",
        "equipment_type": "cardio_machine",
        "weight_basis": "bodyweight",
        "machine_notes": "Track speed (km/h), incline (%), and distance.",
        "form_cues": "Maintain upright posture; avoid holding handrails continuously.",
    },
    {
        "name": "Stationary Bike",
        "muscle_group": "cardio",
        "target_muscle": "aerobic_system",
        "equipment_type": "cardio_machine",
        "weight_basis": "bodyweight",
        "machine_notes": "Set seat height so knee has slight bend at bottom of stroke.",
        "form_cues": "Keep steady cadence (70-90 RPM) in target HR zone.",
    },
    {
        "name": "Elliptical",
        "muscle_group": "cardio",
        "target_muscle": "aerobic_system",
        "equipment_type": "cardio_machine",
        "weight_basis": "bodyweight",
        "machine_notes": "Low-impact full-body cardio.",
        "form_cues": "Keep heels flat on pedals; drive smoothly with arms and legs.",
    },
    {
        "name": "Rowing Machine",
        "muscle_group": "cardio",
        "target_muscle": "aerobic_system",
        "equipment_type": "cardio_machine",
        "weight_basis": "bodyweight",
        "machine_notes": "Set damper 3-5 for general aerobic work.",
        "form_cues": (
            "Drive with legs first, then lean back slightly and pull handle to lower ribs."
        ),
    },
]


class ExercisePrDto(BaseModel):
    max_weight_kg: float = 0.0
    max_reps_at_max_weight: int = 0
    best_epley_1rm_kg: float = 0.0
    total_working_sets: int = 0
    total_volume_kg: float = 0.0


class ExerciseSetHistoryPointDto(BaseModel):
    session_id: int
    local_date: str
    set_number: int
    set_type: str
    weight_kg: float
    reps: int | None = None
    duration_sec: int | None = None
    epley_1rm_kg: float = 0.0
    volume_kg: float = 0.0


class ExerciseHistoryDto(BaseModel):
    exercise_id: int
    name: str
    weight_basis: str
    prs: ExercisePrDto
    ready_to_progress: bool = False
    target_reps_max: int | None = None
    recent_sets: list[ExerciseSetHistoryPointDto]


class MuscleVolumeBucketDto(BaseModel):
    muscle_group: str
    target_muscle: str | None = None
    working_sets: int
    total_volume_kg: float


class WeeklyVolumeWeekDto(BaseModel):
    week_start: str
    week_end: str
    total_working_sets: int
    total_volume_kg: float
    by_muscle_group: list[MuscleVolumeBucketDto]
    by_target_muscle: list[MuscleVolumeBucketDto]


class WeeklyVolumeDto(BaseModel):
    start_date: str
    end_date: str
    total_working_sets: int
    total_volume_kg: float
    by_muscle_group: list[MuscleVolumeBucketDto]
    by_target_muscle: list[MuscleVolumeBucketDto]
    weeks_breakdown: list[WeeklyVolumeWeekDto] = Field(default_factory=list)


class DailyCalorieReconciliationDto(BaseModel):
    local_date: str
    workout_kcal: float
    watch_overlap_kcal: float
    reconciled_workout_kcal: float
    non_workout_watch_kcal: float
    total_active_kcal: float


def compute_tanaka_max_hr(
    birth_year: int | None,
    reference_year: int | None = None,
) -> int:
    """Compute Tanaka max HR (`208 - 0.7 * age`), falling back to `190` when birth_year is unset."""
    if birth_year is None:
        return 190
    ref_year = reference_year or dt.datetime.now(dt.UTC).year
    age = ref_year - birth_year
    if age < 10 or age > 110:
        return 190
    return max(120, min(220, round(208.0 - 0.7 * age)))


def compute_hr_zone(bpm: int, max_hr: int) -> int:
    """Map BPM to 1..5 HR zones based on % of max HR."""
    if max_hr <= 0:
        return 1
    pct = bpm / max_hr
    if pct < 0.60:
        return 1
    if pct < 0.70:
        return 2
    if pct < 0.80:
        return 3
    if pct < 0.90:
        return 4
    return 5


def compute_epley_1rm(weight_kg: float, reps: int) -> float:
    """Compute Epley estimated 1RM (`w * (1 + reps / 30)`)."""
    if weight_kg <= 0 or reps <= 0:
        return 0.0
    if reps == 1:
        return round(weight_kg, 2)
    return round(weight_kg * (1.0 + reps / 30.0), 2)


def effective_set_volume_kg(weight_kg: float, reps: int | None, weight_basis: str) -> float:
    """Compute working set volume accounting for `per_hand` (x2) and `bodyweight` (0)."""
    if reps is None or reps <= 0 or weight_kg <= 0 or weight_basis == "bodyweight":
        return 0.0
    mult = 2.0 if weight_basis == "per_hand" else 1.0
    return round(weight_kg * mult * reps, 2)


def seed_beginner_exercises(
    session: Session,
    user_id: int,
    now_utc: int | None = None,
) -> list[WorkoutExercise]:
    """Idempotently seed the beginner commercial gym machine & cardio catalog for a user."""
    ts = now_utc if now_utc is not None else int(dt.datetime.now(dt.UTC).timestamp())
    existing_rows = session.scalars(
        select(WorkoutExercise).where(
            WorkoutExercise.user_id == user_id,
            WorkoutExercise.deleted_utc.is_(None),
        )
    ).all()
    existing_names = {row.name.strip().lower() for row in existing_rows}
    existing_uuids = {row.client_uuid for row in existing_rows if row.client_uuid}

    created: list[WorkoutExercise] = []
    for item in BEGINNER_EXERCISE_CATALOG:
        name_key = item["name"].strip().lower()
        seed_uuid = str(uuid.uuid5(_SEED_NAMESPACE, f"beginner:{name_key}"))
        if name_key in existing_names or seed_uuid in existing_uuids:
            continue
        row = WorkoutExercise(
            user_id=user_id,
            client_uuid=seed_uuid,
            name=item["name"],
            muscle_group=item["muscle_group"],
            target_muscle=item["target_muscle"],
            equipment_type=item["equipment_type"],
            weight_basis=item["weight_basis"],
            machine_notes=item["machine_notes"],
            form_cues=item["form_cues"],
            demo_video_url=None,
            is_archived=0,
            created_utc=ts,
            updated_utc=ts,
            deleted_utc=None,
        )
        session.add(row)
        created.append(row)

    if created:
        session.flush()
    return created


def query_exercise_history_and_prs(
    session: Session,
    user_id: int,
    exercise_id: int,
    *,
    limit: int = 50,
) -> ExerciseHistoryDto:
    """Return PR summary, double-progression readiness, and recent sets for an exercise."""
    ex = session.scalar(
        select(WorkoutExercise).where(
            WorkoutExercise.exercise_id == exercise_id,
            WorkoutExercise.user_id == user_id,
            WorkoutExercise.deleted_utc.is_(None),
        )
    )
    if ex is None:
        raise ValueError(f"Exercise {exercise_id} not found for user {user_id}")

    stmt = (
        select(WorkoutSet, WorkoutSession)
        .join(WorkoutSession, WorkoutSet.session_id == WorkoutSession.session_id)
        .where(
            WorkoutSet.user_id == user_id,
            WorkoutSet.exercise_id == exercise_id,
            WorkoutSet.deleted_utc.is_(None),
            WorkoutSession.deleted_utc.is_(None),
        )
        .order_by(WorkoutSession.start_ts_utc.desc(), WorkoutSet.set_number.asc())
    )
    rows = session.execute(stmt).all()

    max_weight = 0.0
    max_reps_at_max = 0
    best_1rm = 0.0
    working_sets = 0
    total_vol = 0.0
    recent: list[ExerciseSetHistoryPointDto] = []

    latest_session_id: int | None = None
    latest_working_reps: list[int] = []

    for ws, sess in rows:
        reps_val = ws.reps or 0
        epley = compute_epley_1rm(ws.weight_kg, reps_val) if reps_val > 0 else 0.0
        vol = effective_set_volume_kg(ws.weight_kg, ws.reps, ex.weight_basis)
        if ws.set_type != "warmup":
            working_sets += 1
            total_vol += vol
            if ws.weight_kg > max_weight:
                max_weight = ws.weight_kg
                max_reps_at_max = reps_val
            elif ws.weight_kg == max_weight and reps_val > max_reps_at_max:
                max_reps_at_max = reps_val
            if epley > best_1rm:
                best_1rm = epley

            if latest_session_id is None:
                latest_session_id = sess.session_id
            if sess.session_id == latest_session_id and ws.reps is not None:
                latest_working_reps.append(ws.reps)

        if len(recent) < limit:
            recent.append(
                ExerciseSetHistoryPointDto(
                    session_id=sess.session_id,
                    local_date=sess.local_date,
                    set_number=ws.set_number,
                    set_type=ws.set_type,
                    weight_kg=ws.weight_kg,
                    reps=ws.reps,
                    duration_sec=ws.duration_sec,
                    epley_1rm_kg=epley,
                    volume_kg=vol,
                )
            )

    plan_item = session.scalar(
        select(WorkoutPlanItem)
        .where(
            WorkoutPlanItem.user_id == user_id,
            WorkoutPlanItem.exercise_id == exercise_id,
            WorkoutPlanItem.deleted_utc.is_(None),
        )
        .order_by(WorkoutPlanItem.updated_utc.desc())
    )
    target_reps_max = plan_item.target_reps_max if plan_item else None
    threshold = target_reps_max or 12
    ready = bool(latest_working_reps) and all(r >= threshold for r in latest_working_reps)

    return ExerciseHistoryDto(
        exercise_id=ex.exercise_id,
        name=ex.name,
        weight_basis=ex.weight_basis,
        prs=ExercisePrDto(
            max_weight_kg=round(max_weight, 2),
            max_reps_at_max_weight=max_reps_at_max,
            best_epley_1rm_kg=round(best_1rm, 2),
            total_working_sets=working_sets,
            total_volume_kg=round(total_vol, 2),
        ),
        ready_to_progress=ready,
        target_reps_max=target_reps_max,
        recent_sets=recent,
    )


def query_weekly_volume(
    session: Session,
    user_id: int,
    start_date: str,
    end_date: str,
) -> WeeklyVolumeDto:
    """Aggregate completed working sets & tonnage by muscle_group and target_muscle."""
    stmt = (
        select(WorkoutSet, WorkoutExercise, WorkoutSessionItem)
        .join(WorkoutSession, WorkoutSet.session_id == WorkoutSession.session_id)
        .join(WorkoutExercise, WorkoutSet.exercise_id == WorkoutExercise.exercise_id)
        .join(
            WorkoutSessionItem,
            WorkoutSet.session_item_id == WorkoutSessionItem.session_item_id,
        )
        .where(
            WorkoutSet.user_id == user_id,
            WorkoutSet.deleted_utc.is_(None),
            WorkoutSession.deleted_utc.is_(None),
            WorkoutExercise.deleted_utc.is_(None),
            WorkoutSessionItem.deleted_utc.is_(None),
            WorkoutSession.local_date >= start_date,
            WorkoutSession.local_date <= end_date,
            WorkoutSet.set_type != "warmup",
        )
    )
    rows = session.execute(stmt).all()

    group_sets: dict[str, int] = defaultdict(int)
    group_vol: dict[str, float] = defaultdict(float)
    target_sets: dict[tuple[str, str | None], int] = defaultdict(int)
    target_vol: dict[tuple[str, str | None], float] = defaultdict(float)

    total_sets = 0
    total_vol = 0.0

    for ws, ex, _item in rows:
        vol = effective_set_volume_kg(ws.weight_kg, ws.reps, ex.weight_basis)
        total_sets += 1
        total_vol += vol
        group_sets[ex.muscle_group] += 1
        group_vol[ex.muscle_group] += vol
        t_key = (ex.muscle_group, ex.target_muscle)
        target_sets[t_key] += 1
        target_vol[t_key] += vol

    by_group = [
        MuscleVolumeBucketDto(
            muscle_group=mg,
            target_muscle=None,
            working_sets=group_sets[mg],
            total_volume_kg=round(group_vol[mg], 2),
        )
        for mg in sorted(group_sets.keys())
    ]
    by_target = [
        MuscleVolumeBucketDto(
            muscle_group=mg,
            target_muscle=tm,
            working_sets=target_sets[(mg, tm)],
            total_volume_kg=round(target_vol[(mg, tm)], 2),
        )
        for (mg, tm) in sorted(target_sets.keys(), key=lambda x: (x[0], x[1] or ""))
    ]
    return WeeklyVolumeDto(
        start_date=start_date,
        end_date=end_date,
        total_working_sets=total_sets,
        total_volume_kg=round(total_vol, 2),
        by_muscle_group=by_group,
        by_target_muscle=by_target,
    )


def query_weekly_volume_series(
    session: Session,
    user_id: int,
    weeks: int = 8,
    end_date: str | None = None,
) -> WeeklyVolumeDto:
    """Aggregate completed working sets & tonnage across `weeks` Mon-Sun weeks."""
    end_dt = dt.date.fromisoformat(end_date) if end_date else dt.date.today()
    current_monday = end_dt - dt.timedelta(days=end_dt.weekday())
    first_monday = current_monday - dt.timedelta(weeks=max(1, weeks) - 1)

    overall = query_weekly_volume(session, user_id, first_monday.isoformat(), end_dt.isoformat())
    breakdown: list[WeeklyVolumeWeekDto] = []
    for idx in range(max(1, weeks)):
        w_start = first_monday + dt.timedelta(weeks=idx)
        w_end = min(end_dt, w_start + dt.timedelta(days=6))
        w_dto = query_weekly_volume(session, user_id, w_start.isoformat(), w_end.isoformat())
        breakdown.append(
            WeeklyVolumeWeekDto(
                week_start=w_start.isoformat(),
                week_end=w_end.isoformat(),
                total_working_sets=w_dto.total_working_sets,
                total_volume_kg=w_dto.total_volume_kg,
                by_muscle_group=w_dto.by_muscle_group,
                by_target_muscle=w_dto.by_target_muscle,
            )
        )
    overall.weeks_breakdown = breakdown
    return overall


def reconcile_daily_workout_calories(
    session: Session,
    user_id: int,
    local_date: str,
) -> DailyCalorieReconciliationDto:
    """Reconcile workout session calories with overlapping `activity_15m` watch buckets."""
    sessions = session.scalars(
        select(WorkoutSession).where(
            WorkoutSession.user_id == user_id,
            WorkoutSession.local_date == local_date,
            WorkoutSession.deleted_utc.is_(None),
        )
    ).all()

    buckets = session.scalars(
        select(Activity15m).where(
            Activity15m.user_id == user_id,
            Activity15m.local_date == local_date,
        )
    ).all()

    windows: list[tuple[int, int]] = []
    raw_workout_kcal = 0.0
    for ws in sessions:
        end_ts = (
            ws.end_ts_utc
            if ws.end_ts_utc is not None and ws.end_ts_utc > ws.start_ts_utc
            else ws.start_ts_utc + max(0, ws.active_duration_sec)
        )
        windows.append((ws.start_ts_utc, end_ts))
        raw_workout_kcal += float(ws.calories_burned or 0.0)

    overlap_watch_kcal = 0.0
    non_overlap_watch_kcal = 0.0
    for b in buckets:
        b_start = b.bucket_ts_utc
        b_end = b_start + 900
        overlaps = any(b_start < w_end and b_end > w_start for w_start, w_end in windows)
        if overlaps:
            overlap_watch_kcal += float(b.calories)
        else:
            non_overlap_watch_kcal += float(b.calories)

    reconciled_workout_kcal = max(overlap_watch_kcal, raw_workout_kcal)
    total_active_kcal = reconciled_workout_kcal + non_overlap_watch_kcal
    return DailyCalorieReconciliationDto(
        local_date=local_date,
        workout_kcal=round(raw_workout_kcal, 1),
        watch_overlap_kcal=round(overlap_watch_kcal, 1),
        reconciled_workout_kcal=round(reconciled_workout_kcal, 1),
        non_workout_watch_kcal=round(non_overlap_watch_kcal, 1),
        total_active_kcal=round(total_active_kcal, 1),
    )


def get_user_tanaka_max_hr(session: Session, user_id: int) -> int:
    """Convenience lookup returning Tanaka max HR for a user profile."""
    user = session.get(User, user_id)
    return compute_tanaka_max_hr(user.birth_year if user else None)

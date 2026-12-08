"""Read-only queries and goal-aware nutrition analytics for diet, macros, and Adaptive TDEE."""

from __future__ import annotations

import datetime as dt
from dataclasses import dataclass
from typing import Literal, cast

from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    BodyWeightLog,
    DailyActivitySummary,
    FoodItem,
    MealCombo,
    MealComboItem,
    MealEntry,
    NutritionGoal,
    PendingMealPhoto,
    User,
    WaterLog,
)

GoalType = Literal["fat_loss", "lean_bulk", "recomp", "maintenance", "performance"]
MealType = Literal["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"]
FoodSource = Literal["manual", "open_food_facts", "ocr", "vision_ai"]
AlertPolarity = Literal[
    "on_track",
    "over_cut",
    "under_cut",
    "under_bulk",
    "over_bulk",
    "above_band",
    "below_band",
    "no_goal",
]

KCAL_PER_KG_TISSUE = 7700.0
DEFAULT_RATES_KG_PER_WEEK: dict[GoalType, float] = {
    "fat_loss": -0.5,
    "lean_bulk": 0.25,
    "recomp": 0.0,
    "maintenance": 0.0,
    "performance": 0.15,
}


class FoodItemDto(BaseModel):
    food_id: int
    user_id: int
    client_uuid: str | None = None
    name: str
    brand: str = ""
    barcode: str | None = None
    serving_size_label: str = "1 serving"
    serving_grams: float | None = None
    kcal: float
    protein_g: float | None = None
    carbs_g: float | None = None
    fat_g: float | None = None
    fiber_g: float | None = None
    sugar_g: float | None = None
    sodium_mg: float | None = None
    alcohol_kcal: float | None = None
    is_favorite: bool = False
    source: FoodSource = "manual"
    smart_score: float = 0.0
    times_logged: int = 0
    last_logged_utc: int | None = None
    created_utc: int
    updated_utc: int


class MealComboItemDto(BaseModel):
    combo_item_id: int
    combo_id: int
    food_item_id: int
    quantity_mult: float
    sort_order: int
    food_name: str = ""
    food_kcal: float = 0.0
    food_protein_g: float | None = None
    food_carbs_g: float | None = None
    food_fat_g: float | None = None


class MealComboDto(BaseModel):
    combo_id: int
    user_id: int
    client_uuid: str | None = None
    name: str
    default_meal_type: MealType | None = None
    notes: str = ""
    items: list[MealComboItemDto] = []
    total_kcal: float = 0.0
    total_protein_g: float = 0.0
    created_utc: int
    updated_utc: int


class NutritionGoalDto(BaseModel):
    goal_id: int | None = None
    user_id: int
    client_uuid: str | None = None
    goal_type: GoalType = "maintenance"
    target_rate_kg_per_week: float = 0.0
    target_body_fat_pct: float | None = None
    target_kcal: float
    target_protein_g: float
    target_carbs_g: float | None = None
    target_fat_g: float | None = None
    workout_eatback_pct: int = 0
    water_goal_ml: int = 2000
    is_active: bool = True
    is_default_estimate: bool = False
    created_utc: int | None = None
    updated_utc: int | None = None


class MealEntryDto(BaseModel):
    entry_id: int
    user_id: int
    client_uuid: str | None = None
    local_date: str
    logged_ts_utc: int
    meal_type: MealType
    food_item_id: int | None = None
    name: str
    quantity_mult: float
    serving_label: str
    kcal: float
    protein_g: float | None = None
    carbs_g: float | None = None
    fat_g: float | None = None
    fiber_g: float | None = None
    sugar_g: float | None = None
    sodium_mg: float | None = None
    alcohol_kcal: float | None = None
    source: FoodSource = "manual"
    notes: str = ""
    photo_uuids: list[str] = Field(default_factory=list)
    latitude: float | None = None
    longitude: float | None = None
    created_utc: int
    updated_utc: int


class WaterLogDto(BaseModel):
    water_id: int
    user_id: int
    client_uuid: str | None = None
    local_date: str
    logged_ts_utc: int
    amount_ml: int
    created_utc: int
    updated_utc: int


class MealMarkerDto(BaseModel):
    entry_id: int
    logged_ts_utc: int
    meal_type: MealType
    name: str
    kcal: float
    carbs_g: float | None = None
    protein_g: float | None = None


class DailyNutritionTotals(BaseModel):
    kcal: float = 0.0
    protein_g: float = 0.0
    carbs_g: float = 0.0
    fat_g: float = 0.0
    fiber_g: float = 0.0
    sugar_g: float = 0.0
    sodium_mg: float = 0.0
    alcohol_kcal: float = 0.0
    water_ml: int = 0
    meal_count: int = 0


class DailyGoalSummary(BaseModel):
    goal_type: GoalType
    target_kcal: float
    effective_target_kcal: float
    consumed_kcal: float
    remaining_kcal: float
    target_protein_g: float
    consumed_protein_g: float
    protein_on_track: bool
    alert_polarity: AlertPolarity
    workout_burn_kcal: float = 0.0
    steps: int | None = None
    weight_7d_avg_kg: float | None = None
    weight_7d_delta_kg: float | None = None


class AdaptiveTdeeResult(BaseModel):
    status: Literal["ok", "insufficient_data"]
    window_days: int
    logged_days: int
    weigh_in_count: int
    avg_daily_kcal: float | None = None
    weight_change_kg: float | None = None
    adaptive_tdee_kcal: float | None = None
    recommended_target_kcal: float | None = None
    message: str = ""


class DietDayResponse(BaseModel):
    local_date: str
    totals: DailyNutritionTotals
    goal: NutritionGoalDto
    goal_summary: DailyGoalSummary
    entries: list[MealEntryDto]
    water_logs: list[WaterLogDto]
    meal_markers: list[MealMarkerDto]


class DietRangePoint(BaseModel):
    local_date: str
    kcal: float
    protein_g: float
    carbs_g: float
    fat_g: float
    alcohol_kcal: float
    water_ml: int
    meal_count: int
    target_kcal: float | None = None


class DietRangeResponse(BaseModel):
    from_date: str
    to_date: str
    days: list[DietRangePoint]
    avg_kcal: float | None = None
    avg_protein_g: float | None = None
    avg_water_ml: float | None = None
    logged_days: int
    adaptive_tdee: AdaptiveTdeeResult


def compute_mifflin_st_jeor_bmr(
    *,
    weight_kg: float | None,
    height_cm: float | None,
    age_years: int | None,
    sex: str | None,
) -> float:
    """Compute BMR (kcal/day) using Mifflin-St Jeor with safe defaults for missing fields."""
    w = weight_kg if weight_kg is not None and weight_kg > 0 else 70.0
    h = height_cm if height_cm is not None and height_cm > 0 else 170.0
    a = age_years if age_years is not None and 10 <= age_years <= 120 else 30
    sex_norm = (sex or "").strip().lower()
    if sex_norm in {"male", "m"}:
        s_offset = 5.0
    elif sex_norm in {"female", "f"}:
        s_offset = -161.0
    else:
        s_offset = -78.0
    return 10.0 * w + 6.25 * h - 5.0 * a + s_offset


def compute_default_nutrition_goal(
    *,
    user_id: int,
    weight_kg: float | None = None,
    height_cm: float | None = None,
    age_years: int | None = None,
    sex: str | None = None,
    goal_type: GoalType = "maintenance",
    target_rate_kg_per_week: float | None = None,
    target_body_fat_pct: float | None = None,
    activity_multiplier: float = 1.45,
    workout_eatback_pct: int = 0,
) -> NutritionGoalDto:
    """Initialize goal-aware daily calorie, macro, and water budgets from profile metrics."""
    w = weight_kg if weight_kg is not None and weight_kg > 0 else 70.0
    rate = (
        target_rate_kg_per_week
        if target_rate_kg_per_week is not None
        else DEFAULT_RATES_KG_PER_WEEK[goal_type]
    )
    bmr = compute_mifflin_st_jeor_bmr(
        weight_kg=w, height_cm=height_cm, age_years=age_years, sex=sex
    )
    tdee = bmr * activity_multiplier
    daily_delta = (rate * KCAL_PER_KG_TISSUE) / 7.0
    target_kcal = float(max(1200.0, round(tdee + daily_delta)))

    protein_per_kg = 2.0 if goal_type in {"fat_loss", "recomp"} else 1.8
    target_protein_g = float(round(protein_per_kg * w))
    target_fat_g = float(max(round(0.7 * w), round((0.25 * target_kcal) / 9.0)))
    remaining_kcal = target_kcal - (target_protein_g * 4.0) - (target_fat_g * 9.0)
    target_carbs_g = float(max(0.0, round(remaining_kcal / 4.0)))
    water_goal_ml = int(min(4500, max(1500, round((35.0 * w) / 50.0) * 50)))

    return NutritionGoalDto(
        goal_id=None,
        user_id=user_id,
        goal_type=goal_type,
        target_rate_kg_per_week=rate,
        target_body_fat_pct=target_body_fat_pct,
        target_kcal=target_kcal,
        target_protein_g=target_protein_g,
        target_carbs_g=target_carbs_g,
        target_fat_g=target_fat_g,
        workout_eatback_pct=workout_eatback_pct,
        water_goal_ml=water_goal_ml,
        is_active=True,
        is_default_estimate=True,
    )


def compute_effective_target_kcal(
    target_kcal: float,
    workout_burn_kcal: float,
    workout_eatback_pct: int,
) -> float:
    """Compute effective daily calorie target given optional workout eat-back percentage."""
    pct = max(0, min(100, workout_eatback_pct))
    return round(target_kcal + max(0.0, workout_burn_kcal) * (pct / 100.0), 1)


def evaluate_goal_alert(
    *,
    goal_type: GoalType,
    consumed_kcal: float,
    effective_target_kcal: float,
) -> AlertPolarity:
    """Evaluate goal-aware calorie alert polarity for all 5 fitness goal modes."""
    if effective_target_kcal <= 0:
        return "no_goal"
    tolerance = max(100.0, effective_target_kcal * 0.08)

    if goal_type == "fat_loss":
        if consumed_kcal > effective_target_kcal + tolerance:
            return "over_cut"
        under_threshold = max(250.0, effective_target_kcal * 0.25)
        if consumed_kcal > 0 and consumed_kcal < effective_target_kcal - under_threshold:
            return "under_cut"
        return "on_track"

    if goal_type == "lean_bulk":
        if consumed_kcal < effective_target_kcal - tolerance:
            return "under_bulk"
        over_threshold = max(250.0, effective_target_kcal * 0.20)
        if consumed_kcal > effective_target_kcal + over_threshold:
            return "over_bulk"
        return "on_track"

    # recomp, maintenance, performance use symmetric band tolerance
    if consumed_kcal > effective_target_kcal + tolerance:
        return "above_band"
    if consumed_kcal > 0 and consumed_kcal < effective_target_kcal - tolerance:
        return "below_band"
    return "on_track"


def serialize_food_item(
    row: FoodItem,
    *,
    smart_score: float = 0.0,
    times_logged: int = 0,
    last_logged_utc: int | None = None,
) -> FoodItemDto:
    return FoodItemDto(
        food_id=row.food_id,
        user_id=row.user_id,
        client_uuid=row.client_uuid,
        name=row.name,
        brand=row.brand,
        barcode=row.barcode,
        serving_size_label=row.serving_size_label,
        serving_grams=row.serving_grams,
        kcal=row.kcal,
        protein_g=row.protein_g,
        carbs_g=row.carbs_g,
        fat_g=row.fat_g,
        fiber_g=row.fiber_g,
        sugar_g=row.sugar_g,
        sodium_mg=row.sodium_mg,
        alcohol_kcal=row.alcohol_kcal,
        is_favorite=bool(row.is_favorite),
        source=cast(FoodSource, row.source),
        smart_score=round(smart_score, 2),
        times_logged=times_logged,
        last_logged_utc=last_logged_utc,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def serialize_meal_entry(
    row: MealEntry,
    photo_uuids: list[str] | None = None,
    latitude: float | None = None,
    longitude: float | None = None,
) -> MealEntryDto:
    return MealEntryDto(
        entry_id=row.entry_id,
        user_id=row.user_id,
        client_uuid=row.client_uuid,
        local_date=row.local_date,
        logged_ts_utc=row.logged_ts_utc,
        meal_type=cast(MealType, row.meal_type),
        food_item_id=row.food_item_id,
        name=row.name,
        quantity_mult=row.quantity_mult,
        serving_label=row.serving_label,
        kcal=row.kcal,
        protein_g=row.protein_g,
        carbs_g=row.carbs_g,
        fat_g=row.fat_g,
        fiber_g=row.fiber_g,
        sugar_g=row.sugar_g,
        sodium_mg=row.sodium_mg,
        alcohol_kcal=row.alcohol_kcal,
        source=cast(FoodSource, row.source),
        notes=row.notes,
        photo_uuids=photo_uuids or [],
        latitude=latitude,
        longitude=longitude,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def serialize_water_log(row: WaterLog) -> WaterLogDto:
    return WaterLogDto(
        water_id=row.water_id,
        user_id=row.user_id,
        client_uuid=row.client_uuid,
        local_date=row.local_date,
        logged_ts_utc=row.logged_ts_utc,
        amount_ml=row.amount_ml,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def serialize_nutrition_goal(row: NutritionGoal) -> NutritionGoalDto:
    return NutritionGoalDto(
        goal_id=row.goal_id,
        user_id=row.user_id,
        client_uuid=row.client_uuid,
        goal_type=cast(GoalType, row.goal_type),
        target_rate_kg_per_week=row.target_rate_kg_per_week,
        target_body_fat_pct=row.target_body_fat_pct,
        target_kcal=row.target_kcal,
        target_protein_g=row.target_protein_g,
        target_carbs_g=row.target_carbs_g,
        target_fat_g=row.target_fat_g,
        workout_eatback_pct=row.workout_eatback_pct,
        water_goal_ml=row.water_goal_ml,
        is_active=bool(row.is_active),
        is_default_estimate=False,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


def get_active_nutrition_goal(session: Session, user_id: int) -> NutritionGoalDto:
    """Return the user's active NutritionGoal or compute a Mifflin-St Jeor default estimate."""
    row = (
        session.execute(
            select(NutritionGoal)
            .where(
                NutritionGoal.user_id == user_id,
                NutritionGoal.deleted_utc.is_(None),
                NutritionGoal.is_active == 1,
            )
            .order_by(NutritionGoal.updated_utc.desc(), NutritionGoal.goal_id.desc())
            .limit(1)
        )
        .scalars()
        .first()
    )
    if row is not None:
        return serialize_nutrition_goal(row)

    user = session.get(User, user_id)
    latest_weight = (
        session.execute(
            select(BodyWeightLog.weight_kg)
            .where(BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None))
            .order_by(BodyWeightLog.local_date.desc(), BodyWeightLog.measured_ts_utc.desc())
            .limit(1)
        )
        .scalars()
        .first()
    )
    age_years: int | None = None
    if user is not None and user.birth_year is not None:
        age_years = max(10, dt.datetime.now(dt.UTC).year - user.birth_year)
    return compute_default_nutrition_goal(
        user_id=user_id,
        weight_kg=latest_weight,
        height_cm=user.height_cm if user is not None else None,
        age_years=age_years,
        sex=user.sex if user is not None else None,
    )


def query_smart_food_items(
    session: Session,
    user_id: int,
    *,
    query: str | None = None,
    favorites_only: bool = False,
    meal_type: MealType | None = None,
    now_utc: int | None = None,
    limit: int = 100,
) -> list[FoodItemDto]:
    """Rank food items by favorites, recency, frequency, and ~7-day / meal-window patterns."""
    now = now_utc if now_utc is not None else int(dt.datetime.now(dt.UTC).timestamp())
    stmt = select(FoodItem).where(FoodItem.user_id == user_id, FoodItem.deleted_utc.is_(None))
    if favorites_only:
        stmt = stmt.where(FoodItem.is_favorite == 1)
    if query:
        q = f"%{query.strip().lower()}%"
        stmt = stmt.where(FoodItem.name.ilike(q) | FoodItem.brand.ilike(q))

    items = list(session.execute(stmt).scalars().all())
    if not items:
        return []

    cutoff_90d = now - 90 * 86400
    history_rows = session.execute(
        select(
            MealEntry.food_item_id,
            MealEntry.logged_ts_utc,
            MealEntry.meal_type,
        ).where(
            MealEntry.user_id == user_id,
            MealEntry.deleted_utc.is_(None),
            MealEntry.food_item_id.is_not(None),
            MealEntry.logged_ts_utc >= cutoff_90d,
        )
    ).all()

    @dataclass
    class _FoodHistoryStats:
        count: int = 0
        last_ts: int = 0
        weekly_match: bool = False
        meal_match: bool = False

    stats: dict[int, _FoodHistoryStats] = {}
    for fid, ts, mtype in history_rows:
        if fid is None:
            continue
        entry = stats.setdefault(int(fid), _FoodHistoryStats())
        entry.count += 1
        if ts > entry.last_ts:
            entry.last_ts = ts
        days_ago = (now - ts) / 86400.0
        if 5.0 <= days_ago <= 9.0:
            entry.weekly_match = True
        if meal_type is not None and mtype == meal_type and days_ago <= 14.0:
            entry.meal_match = True

    ranked: list[FoodItemDto] = []
    for item in items:
        st = stats.get(item.food_id)
        count = st.count if st else 0
        last_ts = st.last_ts if st and st.last_ts > 0 else None
        days_since = ((now - last_ts) / 86400.0) if last_ts is not None else 999.0

        score = 0.0
        if item.is_favorite:
            score += 50.0
        score += min(count, 30) * 2.0
        if last_ts is not None:
            score += max(0.0, 30.0 - days_since)
        if st and st.weekly_match:
            score += 25.0
        if st and st.meal_match:
            score += 15.0

        ranked.append(
            serialize_food_item(
                item, smart_score=score, times_logged=count, last_logged_utc=last_ts
            )
        )

    ranked.sort(key=lambda d: (-d.smart_score, -int(d.is_favorite), -d.updated_utc, d.name.lower()))
    return ranked[:limit]


def query_meal_combos(session: Session, user_id: int) -> list[MealComboDto]:
    """Return all non-deleted meal combos with their active ingredient items."""
    combos = (
        session.execute(
            select(MealCombo)
            .where(MealCombo.user_id == user_id, MealCombo.deleted_utc.is_(None))
            .order_by(MealCombo.updated_utc.desc(), MealCombo.name.asc())
        )
        .scalars()
        .all()
    )
    if not combos:
        return []

    combo_ids = [c.combo_id for c in combos]
    rows = session.execute(
        select(MealComboItem, FoodItem)
        .join(FoodItem, MealComboItem.food_item_id == FoodItem.food_id)
        .where(
            MealComboItem.user_id == user_id,
            MealComboItem.combo_id.in_(combo_ids),
            MealComboItem.deleted_utc.is_(None),
            FoodItem.deleted_utc.is_(None),
        )
        .order_by(MealComboItem.sort_order.asc(), MealComboItem.combo_item_id.asc())
    ).all()

    items_by_combo: dict[int, list[MealComboItemDto]] = {}
    for ci, fi in rows:
        items_by_combo.setdefault(ci.combo_id, []).append(
            MealComboItemDto(
                combo_item_id=ci.combo_item_id,
                combo_id=ci.combo_id,
                food_item_id=ci.food_item_id,
                quantity_mult=ci.quantity_mult,
                sort_order=ci.sort_order,
                food_name=fi.name,
                food_kcal=round(fi.kcal * ci.quantity_mult, 1),
                food_protein_g=(
                    round(fi.protein_g * ci.quantity_mult, 1) if fi.protein_g is not None else None
                ),
                food_carbs_g=(
                    round(fi.carbs_g * ci.quantity_mult, 1) if fi.carbs_g is not None else None
                ),
                food_fat_g=round(fi.fat_g * ci.quantity_mult, 1) if fi.fat_g is not None else None,
            )
        )

    result: list[MealComboDto] = []
    for combo in combos:
        c_items = items_by_combo.get(combo.combo_id, [])
        total_kcal = round(sum(i.food_kcal for i in c_items), 1)
        total_protein = round(sum(i.food_protein_g or 0.0 for i in c_items), 1)
        result.append(
            MealComboDto(
                combo_id=combo.combo_id,
                user_id=combo.user_id,
                client_uuid=combo.client_uuid,
                name=combo.name,
                default_meal_type=cast(MealType | None, combo.default_meal_type),
                notes=combo.notes,
                items=c_items,
                total_kcal=total_kcal,
                total_protein_g=total_protein,
                created_utc=combo.created_utc,
                updated_utc=combo.updated_utc,
            )
        )
    return result


def compute_adaptive_tdee(
    session: Session,
    user_id: int,
    *,
    end_date: str | None = None,
    window_days: int = 28,
) -> AdaptiveTdeeResult:
    """Compute Weekly Adaptive TDEE from >=14 days of meal logs and weight trends."""
    end_d = dt.date.fromisoformat(end_date) if end_date else dt.datetime.now(dt.UTC).date()
    start_d = end_d - dt.timedelta(days=max(14, window_days) - 1)
    start_s = start_d.isoformat()
    end_s = end_d.isoformat()

    meal_rows = session.execute(
        select(MealEntry.local_date, MealEntry.kcal).where(
            MealEntry.user_id == user_id,
            MealEntry.deleted_utc.is_(None),
            MealEntry.local_date >= start_s,
            MealEntry.local_date <= end_s,
        )
    ).all()

    kcal_by_day: dict[str, float] = {}
    for d_str, kcal in meal_rows:
        kcal_by_day[d_str] = kcal_by_day.get(d_str, 0.0) + float(kcal)
    logged_days = len(kcal_by_day)
    avg_daily_kcal = round(sum(kcal_by_day.values()) / logged_days, 1) if logged_days > 0 else None

    weight_rows = session.execute(
        select(BodyWeightLog.local_date, BodyWeightLog.measured_ts_utc, BodyWeightLog.weight_kg)
        .where(
            BodyWeightLog.user_id == user_id,
            BodyWeightLog.deleted_utc.is_(None),
            BodyWeightLog.local_date >= start_s,
            BodyWeightLog.local_date <= end_s,
        )
        .order_by(BodyWeightLog.measured_ts_utc.asc())
    ).all()
    weigh_in_count = len(weight_rows)

    if logged_days < 14 or weigh_in_count < 2:
        return AdaptiveTdeeResult(
            status="insufficient_data",
            window_days=window_days,
            logged_days=logged_days,
            weigh_in_count=weigh_in_count,
            avg_daily_kcal=avg_daily_kcal,
            message="Need at least 14 logged diet days and 2 weigh-ins for Adaptive TDEE.",
        )

    first_ts = weight_rows[0][1]
    last_ts = weight_rows[-1][1]
    span_days = (last_ts - first_ts) / 86400.0
    if span_days < 7.0:
        return AdaptiveTdeeResult(
            status="insufficient_data",
            window_days=window_days,
            logged_days=logged_days,
            weigh_in_count=weigh_in_count,
            avg_daily_kcal=avg_daily_kcal,
            message="Weigh-ins must span at least 7 days for Adaptive TDEE.",
        )

    start_window_end = first_ts + 7 * 86400
    end_window_start = last_ts - 7 * 86400
    start_pts = [r for r in weight_rows if r[1] <= start_window_end]
    end_pts = [r for r in weight_rows if r[1] >= end_window_start]

    start_w = sum(r[2] for r in start_pts) / len(start_pts)
    end_w = sum(r[2] for r in end_pts) / len(end_pts)
    start_mean_ts = sum(r[1] for r in start_pts) / len(start_pts)
    end_mean_ts = sum(r[1] for r in end_pts) / len(end_pts)
    effective_span = max(7.0, (end_mean_ts - start_mean_ts) / 86400.0)

    weight_change_kg = round(end_w - start_w, 2)
    daily_surplus = ((end_w - start_w) * KCAL_PER_KG_TISSUE) / effective_span
    assert avg_daily_kcal is not None
    raw_tdee = avg_daily_kcal - daily_surplus
    adaptive_tdee = float(min(6000.0, max(1000.0, round(raw_tdee))))

    goal = get_active_nutrition_goal(session, user_id)
    recommended = float(max(1200.0, round(adaptive_tdee + (goal.target_rate_kg_per_week * 1100.0))))

    return AdaptiveTdeeResult(
        status="ok",
        window_days=window_days,
        logged_days=logged_days,
        weigh_in_count=weigh_in_count,
        avg_daily_kcal=avg_daily_kcal,
        weight_change_kg=weight_change_kg,
        adaptive_tdee_kcal=adaptive_tdee,
        recommended_target_kcal=recommended,
        message="Computed from rolling weight trend and logged calorie intake.",
    )


def query_diet_day(session: Session, user_id: int, local_date: str) -> DietDayResponse:
    """Return full nutrition details, goal summary, water logs, and 24h markers for a day."""
    entry_rows = (
        session.execute(
            select(MealEntry)
            .where(
                MealEntry.user_id == user_id,
                MealEntry.local_date == local_date,
                MealEntry.deleted_utc.is_(None),
            )
            .order_by(MealEntry.logged_ts_utc.asc(), MealEntry.entry_id.asc())
        )
        .scalars()
        .all()
    )
    water_rows = (
        session.execute(
            select(WaterLog)
            .where(
                WaterLog.user_id == user_id,
                WaterLog.local_date == local_date,
                WaterLog.deleted_utc.is_(None),
            )
            .order_by(WaterLog.logged_ts_utc.asc(), WaterLog.water_id.asc())
        )
        .scalars()
        .all()
    )

    entry_uuids = [r.client_uuid for r in entry_rows if r.client_uuid]
    photos_by_entry: dict[str, list[PendingMealPhoto]] = {}
    if entry_uuids:
        linked_photos = (
            session.execute(
                select(PendingMealPhoto)
                .where(
                    PendingMealPhoto.user_id == user_id,
                    PendingMealPhoto.meal_entry_client_uuid.in_(entry_uuids),
                    PendingMealPhoto.deleted_utc.is_(None),
                )
                .order_by(PendingMealPhoto.captured_ts_utc.asc(), PendingMealPhoto.photo_id.asc())
            )
            .scalars()
            .all()
        )
        for p in linked_photos:
            if p.meal_entry_client_uuid:
                photos_by_entry.setdefault(p.meal_entry_client_uuid, []).append(p)

    entries: list[MealEntryDto] = []
    for r in entry_rows:
        linked = photos_by_entry.get(r.client_uuid or "", [])
        p_uuids = [p.client_uuid for p in linked if p.has_image]
        lat = next((p.latitude for p in linked if p.latitude is not None and p.longitude is not None), None)
        lon = next((p.longitude for p in linked if p.latitude is not None and p.longitude is not None), None)
        entries.append(serialize_meal_entry(r, photo_uuids=p_uuids, latitude=lat, longitude=lon))
    water_logs = [serialize_water_log(r) for r in water_rows]

    totals = DailyNutritionTotals(
        kcal=round(sum(e.kcal for e in entries), 1),
        protein_g=round(sum(e.protein_g or 0.0 for e in entries), 1),
        carbs_g=round(sum(e.carbs_g or 0.0 for e in entries), 1),
        fat_g=round(sum(e.fat_g or 0.0 for e in entries), 1),
        fiber_g=round(sum(e.fiber_g or 0.0 for e in entries), 1),
        sugar_g=round(sum(e.sugar_g or 0.0 for e in entries), 1),
        sodium_mg=round(sum(e.sodium_mg or 0.0 for e in entries), 1),
        alcohol_kcal=round(sum(e.alcohol_kcal or 0.0 for e in entries), 1),
        water_ml=sum(w.amount_ml for w in water_logs),
        meal_count=len(entries),
    )

    goal = get_active_nutrition_goal(session, user_id)

    # Pull watch steps / calories for the day if available
    activity_rows = (
        session.execute(
            select(DailyActivitySummary).where(
                DailyActivitySummary.user_id == user_id,
                DailyActivitySummary.local_date == local_date,
            )
        )
        .scalars()
        .all()
    )
    workout_burn_kcal = max((float(a.calories or 0) for a in activity_rows), default=0.0)
    steps = max(
        (int(a.total_steps) for a in activity_rows if a.total_steps is not None), default=None
    )

    effective_target = compute_effective_target_kcal(
        goal.target_kcal, workout_burn_kcal, goal.workout_eatback_pct
    )
    polarity = evaluate_goal_alert(
        goal_type=goal.goal_type,
        consumed_kcal=totals.kcal,
        effective_target_kcal=effective_target,
    )

    # 7-day rolling weight average & delta
    target_d = dt.date.fromisoformat(local_date)
    w7_start = (target_d - dt.timedelta(days=6)).isoformat()
    w14_start = (target_d - dt.timedelta(days=13)).isoformat()
    recent_weights = session.execute(
        select(BodyWeightLog.local_date, BodyWeightLog.weight_kg).where(
            BodyWeightLog.user_id == user_id,
            BodyWeightLog.deleted_utc.is_(None),
            BodyWeightLog.local_date >= w14_start,
            BodyWeightLog.local_date <= local_date,
        )
    ).all()
    cur_7d = [float(w) for d_s, w in recent_weights if d_s >= w7_start]
    prev_7d = [float(w) for d_s, w in recent_weights if d_s < w7_start]
    weight_7d_avg = round(sum(cur_7d) / len(cur_7d), 2) if cur_7d else None
    weight_7d_delta = (
        round(weight_7d_avg - (sum(prev_7d) / len(prev_7d)), 2)
        if weight_7d_avg is not None and prev_7d
        else None
    )

    summary = DailyGoalSummary(
        goal_type=goal.goal_type,
        target_kcal=goal.target_kcal,
        effective_target_kcal=effective_target,
        consumed_kcal=totals.kcal,
        remaining_kcal=round(effective_target - totals.kcal, 1),
        target_protein_g=goal.target_protein_g,
        consumed_protein_g=totals.protein_g,
        protein_on_track=(
            totals.protein_g >= (goal.target_protein_g * 0.85)
            if goal.target_protein_g > 0
            else True
        ),
        alert_polarity=polarity,
        workout_burn_kcal=workout_burn_kcal,
        steps=steps,
        weight_7d_avg_kg=weight_7d_avg,
        weight_7d_delta_kg=weight_7d_delta,
    )

    markers = [
        MealMarkerDto(
            entry_id=e.entry_id,
            logged_ts_utc=e.logged_ts_utc,
            meal_type=e.meal_type,
            name=e.name,
            kcal=e.kcal,
            carbs_g=e.carbs_g,
            protein_g=e.protein_g,
        )
        for e in entries
    ]

    return DietDayResponse(
        local_date=local_date,
        totals=totals,
        goal=goal,
        goal_summary=summary,
        entries=entries,
        water_logs=water_logs,
        meal_markers=markers,
    )


def query_diet_range(
    session: Session,
    user_id: int,
    *,
    from_date: str,
    to_date: str,
) -> DietRangeResponse:
    """Return daily nutrition rollups across a date range plus Adaptive TDEE."""
    goal = get_active_nutrition_goal(session, user_id)
    meal_rows = (
        session.execute(
            select(MealEntry).where(
                MealEntry.user_id == user_id,
                MealEntry.deleted_utc.is_(None),
                MealEntry.local_date >= from_date,
                MealEntry.local_date <= to_date,
            )
        )
        .scalars()
        .all()
    )
    water_rows = (
        session.execute(
            select(WaterLog).where(
                WaterLog.user_id == user_id,
                WaterLog.deleted_utc.is_(None),
                WaterLog.local_date >= from_date,
                WaterLog.local_date <= to_date,
            )
        )
        .scalars()
        .all()
    )

    by_day: dict[str, dict[str, float | int]] = {}
    for m in meal_rows:
        bucket = by_day.setdefault(
            m.local_date,
            {
                "kcal": 0.0,
                "protein_g": 0.0,
                "carbs_g": 0.0,
                "fat_g": 0.0,
                "alcohol_kcal": 0.0,
                "water_ml": 0,
                "meal_count": 0,
            },
        )
        bucket["kcal"] = float(bucket["kcal"]) + float(m.kcal)
        bucket["protein_g"] = float(bucket["protein_g"]) + float(m.protein_g or 0.0)
        bucket["carbs_g"] = float(bucket["carbs_g"]) + float(m.carbs_g or 0.0)
        bucket["fat_g"] = float(bucket["fat_g"]) + float(m.fat_g or 0.0)
        bucket["alcohol_kcal"] = float(bucket["alcohol_kcal"]) + float(m.alcohol_kcal or 0.0)
        bucket["meal_count"] = int(bucket["meal_count"]) + 1

    for w in water_rows:
        bucket = by_day.setdefault(
            w.local_date,
            {
                "kcal": 0.0,
                "protein_g": 0.0,
                "carbs_g": 0.0,
                "fat_g": 0.0,
                "alcohol_kcal": 0.0,
                "water_ml": 0,
                "meal_count": 0,
            },
        )
        bucket["water_ml"] = int(bucket["water_ml"]) + int(w.amount_ml)

    start_d = dt.date.fromisoformat(from_date)
    end_d = dt.date.fromisoformat(to_date)
    num_days = max(1, (end_d - start_d).days + 1)
    days: list[DietRangePoint] = []
    for offset in range(num_days):
        d_str = (start_d + dt.timedelta(days=offset)).isoformat()
        b = by_day.get(d_str)
        days.append(
            DietRangePoint(
                local_date=d_str,
                kcal=round(float(b["kcal"]), 1) if b else 0.0,
                protein_g=round(float(b["protein_g"]), 1) if b else 0.0,
                carbs_g=round(float(b["carbs_g"]), 1) if b else 0.0,
                fat_g=round(float(b["fat_g"]), 1) if b else 0.0,
                alcohol_kcal=round(float(b["alcohol_kcal"]), 1) if b else 0.0,
                water_ml=int(b["water_ml"]) if b else 0,
                meal_count=int(b["meal_count"]) if b else 0,
                target_kcal=goal.target_kcal,
            )
        )

    logged_meal_days = [d for d in days if d.meal_count > 0]
    logged_count = len(logged_meal_days)
    avg_kcal = (
        round(sum(d.kcal for d in logged_meal_days) / logged_count, 1) if logged_count > 0 else None
    )
    avg_protein = (
        round(sum(d.protein_g for d in logged_meal_days) / logged_count, 1)
        if logged_count > 0
        else None
    )
    water_days = [d for d in days if d.water_ml > 0]
    avg_water = (
        round(sum(d.water_ml for d in water_days) / len(water_days), 1) if water_days else None
    )

    adaptive = compute_adaptive_tdee(
        session, user_id, end_date=to_date, window_days=max(28, num_days)
    )

    return DietRangeResponse(
        from_date=from_date,
        to_date=to_date,
        days=days,
        avg_kcal=avg_kcal,
        avg_protein_g=avg_protein,
        avg_water_ml=avg_water,
        logged_days=logged_count,
        adaptive_tdee=adaptive,
    )

"""Diet & Nutrition REST API endpoints (/api/v1/diet/*) + optional OFF/VLM proxy."""

from __future__ import annotations

import base64
import datetime as dt
import json
import os
import time
import uuid
from pathlib import Path
from typing import Annotated, Literal

import httpx
from fastapi import APIRouter, HTTPException, Query, Request
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    FoodItem,
    MealCombo,
    MealComboItem,
    MealEntry,
    NutritionGoal,
    PendingMealPhoto,
    WaterLog,
)
from core.db.repository import WatchRepository
from core.queries.diet import (
    DietDayResponse,
    DietRangeResponse,
    FoodItemDto,
    FoodSource,
    GoalType,
    MealComboDto,
    MealEntryDto,
    MealType,
    NutritionGoalDto,
    WaterLogDto,
    compute_default_nutrition_goal,
    get_active_nutrition_goal,
    query_diet_day,
    query_diet_range,
    query_meal_combos,
    query_smart_food_items,
    serialize_food_item,
    serialize_meal_entry,
    serialize_nutrition_goal,
    serialize_water_log,
)
from core.queries.merge import resolve_user_in_session
from core.sync.mobile import ensure_alcohol_daily_note_tag

router = APIRouter(prefix="/api/v1/diet", tags=["diet"])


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


# ------------------------------------------------------------------
# Request Schemas
# ------------------------------------------------------------------


class NutritionGoalUpsertRequest(BaseModel):
    goal_type: GoalType = "maintenance"
    target_rate_kg_per_week: float | None = None
    target_body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    target_kcal: float | None = Field(default=None, gt=0.0)
    target_protein_g: float | None = Field(default=None, ge=0.0)
    target_carbs_g: float | None = Field(default=None, ge=0.0)
    target_fat_g: float | None = Field(default=None, ge=0.0)
    workout_eatback_pct: int = Field(default=0, ge=0, le=100)
    water_goal_ml: int | None = Field(default=None, gt=0)


class FoodItemCreateRequest(BaseModel):
    name: str = Field(min_length=1, max_length=200)
    brand: str = ""
    barcode: str | None = None
    serving_size_label: str = "1 serving"
    serving_grams: float | None = Field(default=None, gt=0.0)
    kcal: float = Field(ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    is_favorite: bool = False
    source: FoodSource = "manual"


class FoodItemUpdateRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=200)
    brand: str | None = None
    barcode: str | None = None
    serving_size_label: str | None = None
    serving_grams: float | None = Field(default=None, gt=0.0)
    kcal: float | None = Field(default=None, ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    is_favorite: bool | None = None


class MealComboItemInput(BaseModel):
    food_item_id: int
    quantity_mult: float = Field(default=1.0, gt=0.0)
    sort_order: int = 0


class MealComboCreateRequest(BaseModel):
    name: str = Field(min_length=1, max_length=200)
    default_meal_type: MealType | None = None
    notes: str = ""
    items: list[MealComboItemInput] = Field(default_factory=list)


class MealComboUpdateRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=200)
    default_meal_type: MealType | None = None
    notes: str | None = None
    items: list[MealComboItemInput] | None = None


class MealEntryCreateRequest(BaseModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    logged_ts_utc: int | None = None
    meal_type: MealType = "snack"
    food_item_id: int | None = None
    name: str = Field(min_length=1, max_length=200)
    quantity_mult: float = Field(default=1.0, gt=0.0)
    serving_label: str = "1 serving"
    kcal: float = Field(ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    source: FoodSource = "manual"
    notes: str = ""


class MealEntryUpdateRequest(BaseModel):
    local_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    logged_ts_utc: int | None = None
    meal_type: MealType | None = None
    name: str | None = Field(default=None, min_length=1, max_length=200)
    quantity_mult: float | None = Field(default=None, gt=0.0)
    serving_label: str | None = None
    kcal: float | None = Field(default=None, ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    notes: str | None = None


class CopyYesterdayRequest(BaseModel):
    target_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    meal_type: MealType | None = None


class WaterLogCreateRequest(BaseModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    logged_ts_utc: int | None = None
    amount_ml: int = Field(gt=0, le=10000)


class DeleteResponse(BaseModel):
    id: int
    deleted: bool


class EstimateTextRequest(BaseModel):
    text: str = Field(min_length=2, max_length=1000)


class EstimatePhotoRequest(BaseModel):
    image_base64: str = Field(min_length=16)
    hint: str = ""


class EstimatedNutritionResponse(BaseModel):
    name: str
    serving_size_label: str = "1 serving"
    kcal: float
    protein_g: float | None = None
    carbs_g: float | None = None
    fat_g: float | None = None
    source: Literal["ocr", "vision_ai"] = "vision_ai"
    confidence_note: str = ""


# ------------------------------------------------------------------
# Day, Range & Goals
# ------------------------------------------------------------------


@router.get("/day", response_model=DietDayResponse)
def get_diet_day(
    request: Request,
    date: Annotated[str | None, Query(pattern=r"^\d{4}-\d{2}-\d{2}$")] = None,
    user_id: Annotated[str | None, Query()] = None,
) -> DietDayResponse:
    target_date = _validate_iso_date(date) if date else dt.datetime.now(dt.UTC).date().isoformat()
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_diet_day(sess, uid, target_date)


@router.get("/range", response_model=DietRangeResponse)
def get_diet_range(
    request: Request,
    from_date: Annotated[str, Query(alias="from", pattern=r"^\d{4}-\d{2}-\d{2}$")],
    to_date: Annotated[str, Query(alias="to", pattern=r"^\d{4}-\d{2}-\d{2}$")],
    user_id: Annotated[str | None, Query()] = None,
) -> DietRangeResponse:
    f_date = _validate_iso_date(from_date)
    t_date = _validate_iso_date(to_date)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_diet_range(sess, uid, from_date=f_date, to_date=t_date)


@router.get("/goals", response_model=NutritionGoalDto)
def get_diet_goals(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
) -> NutritionGoalDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return get_active_nutrition_goal(sess, uid)


@router.put("/goals", response_model=NutritionGoalDto)
def upsert_diet_goals(
    request: Request,
    body: NutritionGoalUpsertRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> NutritionGoalDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        defaults = compute_default_nutrition_goal(
            user_id=uid,
            goal_type=body.goal_type,
            target_rate_kg_per_week=body.target_rate_kg_per_week,
            target_body_fat_pct=body.target_body_fat_pct,
            workout_eatback_pct=body.workout_eatback_pct,
        )

    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        existing_goals = (
            w_sess.execute(
                select(NutritionGoal).where(
                    NutritionGoal.user_id == uid,
                    NutritionGoal.deleted_utc.is_(None),
                    NutritionGoal.is_active == 1,
                )
            )
            .scalars()
            .all()
        )
        for g in existing_goals:
            g.is_active = 0
            g.updated_utc = now

        new_goal = NutritionGoal(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            goal_type=body.goal_type,
            target_rate_kg_per_week=defaults.target_rate_kg_per_week,
            target_body_fat_pct=body.target_body_fat_pct,
            target_kcal=body.target_kcal if body.target_kcal is not None else defaults.target_kcal,
            target_protein_g=(
                body.target_protein_g
                if body.target_protein_g is not None
                else defaults.target_protein_g
            ),
            target_carbs_g=(
                body.target_carbs_g if body.target_carbs_g is not None else defaults.target_carbs_g
            ),
            target_fat_g=(
                body.target_fat_g if body.target_fat_g is not None else defaults.target_fat_g
            ),
            workout_eatback_pct=body.workout_eatback_pct,
            water_goal_ml=(
                body.water_goal_ml if body.water_goal_ml is not None else defaults.water_goal_ml
            ),
            is_active=1,
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(new_goal)
        w_sess.flush()
        return serialize_nutrition_goal(new_goal)


# ------------------------------------------------------------------
# Meal Entries
# ------------------------------------------------------------------


@router.get("/entries", response_model=list[MealEntryDto])
def list_meal_entries(
    request: Request,
    date: Annotated[str | None, Query(pattern=r"^\d{4}-\d{2}-\d{2}$")] = None,
    user_id: Annotated[str | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=500)] = 200,
) -> list[MealEntryDto]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        stmt = select(MealEntry).where(
            MealEntry.user_id == uid,
            MealEntry.deleted_utc.is_(None),
        )
        if date:
            stmt = stmt.where(MealEntry.local_date == _validate_iso_date(date))
        rows = (
            sess.execute(
                stmt.order_by(MealEntry.logged_ts_utc.desc(), MealEntry.entry_id.desc()).limit(
                    limit
                )
            )
            .scalars()
            .all()
        )
        return [serialize_meal_entry(r) for r in rows]


@router.post("/entries", response_model=MealEntryDto, status_code=201)
def create_meal_entry(
    request: Request,
    body: MealEntryCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> MealEntryDto:
    local_date = _validate_iso_date(body.local_date)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    ts = body.logged_ts_utc if body.logged_ts_utc is not None else now
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = MealEntry(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            local_date=local_date,
            logged_ts_utc=ts,
            meal_type=body.meal_type,
            food_item_id=body.food_item_id,
            name=body.name.strip(),
            quantity_mult=body.quantity_mult,
            serving_label=body.serving_label.strip() or "1 serving",
            kcal=float(body.kcal),
            protein_g=body.protein_g,
            carbs_g=body.carbs_g,
            fat_g=body.fat_g,
            fiber_g=body.fiber_g,
            sugar_g=body.sugar_g,
            sodium_mg=body.sodium_mg,
            alcohol_kcal=body.alcohol_kcal,
            source=body.source,
            notes=body.notes.strip(),
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(row)
        w_sess.flush()
        if (body.alcohol_kcal or 0.0) > 0:
            ensure_alcohol_daily_note_tag(w_sess, user_id=uid, local_date=local_date, now_utc=now)
        return serialize_meal_entry(row)


@router.put("/entries/{entry_id}", response_model=MealEntryDto)
def update_meal_entry(
    request: Request,
    entry_id: int,
    body: MealEntryUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> MealEntryDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = w_sess.execute(
            select(MealEntry).where(
                MealEntry.entry_id == entry_id,
                MealEntry.user_id == uid,
                MealEntry.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail=f"Meal entry {entry_id} not found")
        if body.local_date is not None:
            row.local_date = _validate_iso_date(body.local_date)
        if body.logged_ts_utc is not None:
            row.logged_ts_utc = body.logged_ts_utc
        if body.meal_type is not None:
            row.meal_type = body.meal_type
        if body.name is not None:
            row.name = body.name.strip()
        if body.quantity_mult is not None:
            row.quantity_mult = body.quantity_mult
        if body.serving_label is not None:
            row.serving_label = body.serving_label.strip() or "1 serving"
        if body.kcal is not None:
            row.kcal = float(body.kcal)
        if body.protein_g is not None:
            row.protein_g = body.protein_g
        if body.carbs_g is not None:
            row.carbs_g = body.carbs_g
        if body.fat_g is not None:
            row.fat_g = body.fat_g
        if body.fiber_g is not None:
            row.fiber_g = body.fiber_g
        if body.sugar_g is not None:
            row.sugar_g = body.sugar_g
        if body.sodium_mg is not None:
            row.sodium_mg = body.sodium_mg
        if body.alcohol_kcal is not None:
            row.alcohol_kcal = body.alcohol_kcal
        if body.notes is not None:
            row.notes = body.notes.strip()
        row.updated_utc = now
        if (row.alcohol_kcal or 0.0) > 0:
            ensure_alcohol_daily_note_tag(
                w_sess, user_id=uid, local_date=row.local_date, now_utc=now
            )
        return serialize_meal_entry(row)


@router.delete("/entries/{entry_id}", response_model=DeleteResponse)
def delete_meal_entry(
    request: Request,
    entry_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> DeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = w_sess.execute(
            select(MealEntry).where(
                MealEntry.entry_id == entry_id,
                MealEntry.user_id == uid,
                MealEntry.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail=f"Meal entry {entry_id} not found")
        row.deleted_utc = now
        row.updated_utc = now
    return DeleteResponse(id=entry_id, deleted=True)


@router.post("/entries/copy-yesterday", response_model=list[MealEntryDto], status_code=201)
def copy_yesterday_entries(
    request: Request,
    body: CopyYesterdayRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> list[MealEntryDto]:
    target_date = _validate_iso_date(body.target_date)
    yesterday_date = (dt.date.fromisoformat(target_date) - dt.timedelta(days=1)).isoformat()
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    created: list[MealEntryDto] = []
    with repo.session() as w_sess, w_sess.begin():
        stmt = select(MealEntry).where(
            MealEntry.user_id == uid,
            MealEntry.local_date == yesterday_date,
            MealEntry.deleted_utc.is_(None),
        )
        if body.meal_type is not None:
            stmt = stmt.where(MealEntry.meal_type == body.meal_type)
        prev_rows = w_sess.execute(stmt.order_by(MealEntry.logged_ts_utc.asc())).scalars().all()
        for src in prev_rows:
            copy_row = MealEntry(
                user_id=uid,
                client_uuid=str(uuid.uuid4()),
                local_date=target_date,
                logged_ts_utc=src.logged_ts_utc + 86400,
                meal_type=src.meal_type,
                food_item_id=src.food_item_id,
                name=src.name,
                quantity_mult=src.quantity_mult,
                serving_label=src.serving_label,
                kcal=src.kcal,
                protein_g=src.protein_g,
                carbs_g=src.carbs_g,
                fat_g=src.fat_g,
                fiber_g=src.fiber_g,
                sugar_g=src.sugar_g,
                sodium_mg=src.sodium_mg,
                alcohol_kcal=src.alcohol_kcal,
                source=src.source,
                notes=src.notes,
                created_utc=now,
                updated_utc=now,
            )
            w_sess.add(copy_row)
            w_sess.flush()
            if (copy_row.alcohol_kcal or 0.0) > 0:
                ensure_alcohol_daily_note_tag(
                    w_sess, user_id=uid, local_date=target_date, now_utc=now
                )
            created.append(serialize_meal_entry(copy_row))
    return created


# ------------------------------------------------------------------
# Foods Library
# ------------------------------------------------------------------


@router.get("/foods", response_model=list[FoodItemDto])
def list_food_items(
    request: Request,
    q: Annotated[str | None, Query()] = None,
    favorites_only: Annotated[bool, Query()] = False,
    meal_type: Annotated[MealType | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=300)] = 100,
    user_id: Annotated[str | None, Query()] = None,
) -> list[FoodItemDto]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_smart_food_items(
            sess,
            uid,
            query=q,
            favorites_only=favorites_only,
            meal_type=meal_type,
            limit=limit,
        )


@router.post("/foods", response_model=FoodItemDto, status_code=201)
def create_food_item(
    request: Request,
    body: FoodItemCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> FoodItemDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = FoodItem(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            name=body.name.strip(),
            brand=body.brand.strip(),
            barcode=body.barcode.strip() if body.barcode else None,
            serving_size_label=body.serving_size_label.strip() or "1 serving",
            serving_grams=body.serving_grams,
            kcal=float(body.kcal),
            protein_g=body.protein_g,
            carbs_g=body.carbs_g,
            fat_g=body.fat_g,
            fiber_g=body.fiber_g,
            sugar_g=body.sugar_g,
            sodium_mg=body.sodium_mg,
            alcohol_kcal=body.alcohol_kcal,
            is_favorite=1 if body.is_favorite else 0,
            source=body.source,
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(row)
        w_sess.flush()
        return serialize_food_item(row)


@router.put("/foods/{food_id}", response_model=FoodItemDto)
def update_food_item(
    request: Request,
    food_id: int,
    body: FoodItemUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> FoodItemDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = w_sess.execute(
            select(FoodItem).where(
                FoodItem.food_id == food_id,
                FoodItem.user_id == uid,
                FoodItem.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail=f"Food item {food_id} not found")
        if body.name is not None:
            row.name = body.name.strip()
        if body.brand is not None:
            row.brand = body.brand.strip()
        if body.barcode is not None:
            row.barcode = body.barcode.strip() or None
        if body.serving_size_label is not None:
            row.serving_size_label = body.serving_size_label.strip() or "1 serving"
        if body.serving_grams is not None:
            row.serving_grams = body.serving_grams
        if body.kcal is not None:
            row.kcal = float(body.kcal)
        if body.protein_g is not None:
            row.protein_g = body.protein_g
        if body.carbs_g is not None:
            row.carbs_g = body.carbs_g
        if body.fat_g is not None:
            row.fat_g = body.fat_g
        if body.fiber_g is not None:
            row.fiber_g = body.fiber_g
        if body.sugar_g is not None:
            row.sugar_g = body.sugar_g
        if body.sodium_mg is not None:
            row.sodium_mg = body.sodium_mg
        if body.alcohol_kcal is not None:
            row.alcohol_kcal = body.alcohol_kcal
        if body.is_favorite is not None:
            row.is_favorite = 1 if body.is_favorite else 0
        row.updated_utc = now
        return serialize_food_item(row)


@router.delete("/foods/{food_id}", response_model=DeleteResponse)
def delete_food_item(
    request: Request,
    food_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> DeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = w_sess.execute(
            select(FoodItem).where(
                FoodItem.food_id == food_id,
                FoodItem.user_id == uid,
                FoodItem.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail=f"Food item {food_id} not found")
        row.deleted_utc = now
        row.updated_utc = now
    return DeleteResponse(id=food_id, deleted=True)


# ------------------------------------------------------------------
# Meal Combos
# ------------------------------------------------------------------


@router.get("/combos", response_model=list[MealComboDto])
def list_meal_combos(
    request: Request,
    user_id: Annotated[str | None, Query()] = None,
) -> list[MealComboDto]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        return query_meal_combos(sess, uid)


@router.post("/combos", response_model=MealComboDto, status_code=201)
def create_meal_combo(
    request: Request,
    body: MealComboCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> MealComboDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        combo = MealCombo(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            name=body.name.strip(),
            default_meal_type=body.default_meal_type,
            notes=body.notes.strip(),
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(combo)
        w_sess.flush()
        for item in body.items:
            w_sess.add(
                MealComboItem(
                    user_id=uid,
                    client_uuid=str(uuid.uuid4()),
                    combo_id=combo.combo_id,
                    food_item_id=item.food_item_id,
                    quantity_mult=item.quantity_mult,
                    sort_order=item.sort_order,
                    created_utc=now,
                    updated_utc=now,
                )
            )
        w_sess.flush()
        combos = [c for c in query_meal_combos(w_sess, uid) if c.combo_id == combo.combo_id]
        return combos[0]


@router.put("/combos/{combo_id}", response_model=MealComboDto)
def update_meal_combo(
    request: Request,
    combo_id: int,
    body: MealComboUpdateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> MealComboDto:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        combo = w_sess.execute(
            select(MealCombo).where(
                MealCombo.combo_id == combo_id,
                MealCombo.user_id == uid,
                MealCombo.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if combo is None:
            raise HTTPException(status_code=404, detail=f"Meal combo {combo_id} not found")
        if body.name is not None:
            combo.name = body.name.strip()
        if body.default_meal_type is not None:
            combo.default_meal_type = body.default_meal_type
        if body.notes is not None:
            combo.notes = body.notes.strip()
        combo.updated_utc = now
        if body.items is not None:
            old_items = (
                w_sess.execute(
                    select(MealComboItem).where(
                        MealComboItem.combo_id == combo_id,
                        MealComboItem.deleted_utc.is_(None),
                    )
                )
                .scalars()
                .all()
            )
            for old in old_items:
                old.deleted_utc = now
                old.updated_utc = now
            for item in body.items:
                w_sess.add(
                    MealComboItem(
                        user_id=uid,
                        client_uuid=str(uuid.uuid4()),
                        combo_id=combo_id,
                        food_item_id=item.food_item_id,
                        quantity_mult=item.quantity_mult,
                        sort_order=item.sort_order,
                        created_utc=now,
                        updated_utc=now,
                    )
                )
        w_sess.flush()
        combos = [c for c in query_meal_combos(w_sess, uid) if c.combo_id == combo_id]
        return combos[0]


@router.delete("/combos/{combo_id}", response_model=DeleteResponse)
def delete_meal_combo(
    request: Request,
    combo_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> DeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        combo = w_sess.execute(
            select(MealCombo).where(
                MealCombo.combo_id == combo_id,
                MealCombo.user_id == uid,
                MealCombo.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if combo is None:
            raise HTTPException(status_code=404, detail=f"Meal combo {combo_id} not found")
        combo.deleted_utc = now
        combo.updated_utc = now
    return DeleteResponse(id=combo_id, deleted=True)


# ------------------------------------------------------------------
# Water Logs
# ------------------------------------------------------------------


@router.post("/water", response_model=WaterLogDto, status_code=201)
def create_water_log(
    request: Request,
    body: WaterLogCreateRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> WaterLogDto:
    local_date = _validate_iso_date(body.local_date)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    ts = body.logged_ts_utc if body.logged_ts_utc is not None else now
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = WaterLog(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            local_date=local_date,
            logged_ts_utc=ts,
            amount_ml=body.amount_ml,
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(row)
        w_sess.flush()
        return serialize_water_log(row)


@router.delete("/water/{water_id}", response_model=DeleteResponse)
def delete_water_log(
    request: Request,
    water_id: int,
    user_id: Annotated[str | None, Query()] = None,
) -> DeleteResponse:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        row = w_sess.execute(
            select(WaterLog).where(
                WaterLog.water_id == water_id,
                WaterLog.user_id == uid,
                WaterLog.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail=f"Water log {water_id} not found")
        row.deleted_utc = now
        row.updated_utc = now
    return DeleteResponse(id=water_id, deleted=True)


# ------------------------------------------------------------------
# Optional Barcode (Open Food Facts) & AI Estimator Proxy
# ------------------------------------------------------------------


@router.get("/barcode/{code}", response_model=FoodItemDto)
def lookup_barcode(
    request: Request,
    code: str,
    user_id: Annotated[str | None, Query()] = None,
) -> FoodItemDto:
    clean_code = code.strip()
    if not clean_code:
        raise HTTPException(status_code=422, detail="Barcode must not be empty")
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        local_hit = sess.execute(
            select(FoodItem)
            .where(
                FoodItem.user_id == uid,
                FoodItem.barcode == clean_code,
                FoodItem.deleted_utc.is_(None),
            )
            .limit(1)
        ).scalar_one_or_none()
        if local_hit is not None:
            return serialize_food_item(local_hit)

    off_base = os.environ.get("WATCH_OFF_API_URL", "").strip()
    if not off_base:
        raise HTTPException(
            status_code=503,
            detail="External Open Food Facts lookup is disabled (set WATCH_OFF_API_URL to enable).",
        )

    url = f"{off_base.rstrip('/')}/api/v2/product/{clean_code}.json"
    try:
        resp = httpx.get(url, timeout=6.0)
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail=f"Barcode lookup failed: {exc}") from exc
    if resp.status_code == 404:
        raise HTTPException(status_code=404, detail=f"Barcode '{clean_code}' not found")
    resp.raise_for_status()
    payload = resp.json()
    product = payload.get("product") or {}
    if payload.get("status") == 0 or not product:
        raise HTTPException(status_code=404, detail=f"Barcode '{clean_code}' not found")

    nutriments = product.get("nutriments") or {}
    kcal = float(nutriments.get("energy-kcal_serving") or nutriments.get("energy-kcal_100g") or 0.0)
    protein = nutriments.get("proteins_serving") or nutriments.get("proteins_100g")
    carbs = nutriments.get("carbohydrates_serving") or nutriments.get("carbohydrates_100g")
    fat = nutriments.get("fat_serving") or nutriments.get("fat_100g")
    name = (product.get("product_name") or f"Product {clean_code}").strip()[:200]
    brand = (product.get("brands") or "").strip()[:160]
    serving_label = (product.get("serving_size") or "100g").strip()[:80]

    now = int(time.time())
    repo = _get_repo(request)
    with repo.session() as w_sess, w_sess.begin():
        cached = FoodItem(
            user_id=uid,
            client_uuid=str(uuid.uuid4()),
            name=name,
            brand=brand,
            barcode=clean_code,
            serving_size_label=serving_label,
            kcal=max(0.0, kcal),
            protein_g=float(protein) if protein is not None else None,
            carbs_g=float(carbs) if carbs is not None else None,
            fat_g=float(fat) if fat is not None else None,
            source="open_food_facts",
            created_utc=now,
            updated_utc=now,
        )
        w_sess.add(cached)
        w_sess.flush()
        return serialize_food_item(cached)


def _call_vlm_endpoint(payload: dict[str, object]) -> EstimatedNutritionResponse:
    vlm_url = os.environ.get("WATCH_VLM_API_URL", "").strip()
    if not vlm_url:
        raise HTTPException(
            status_code=503,
            detail="AI meal estimator is not configured (set WATCH_VLM_API_URL to enable).",
        )
    try:
        resp = httpx.post(vlm_url, json=payload, timeout=20.0)
        resp.raise_for_status()
        data = resp.json()
    except (httpx.HTTPError, ValueError) as exc:
        raise HTTPException(status_code=502, detail=f"AI estimator request failed: {exc}") from exc

    # Support either direct JSON fields or Ollama / OpenAI-style message content JSON
    if "kcal" in data and "name" in data:
        return EstimatedNutritionResponse(**data)
    content = ""
    if isinstance(data.get("message"), dict):
        content = str(data["message"].get("content", ""))
    elif isinstance(data.get("choices"), list) and data["choices"]:
        content = str(data["choices"][0].get("message", {}).get("content", ""))
    try:
        parsed = json.loads(content)
        return EstimatedNutritionResponse(**parsed)
    except (ValueError, TypeError) as exc:
        raise HTTPException(
            status_code=502, detail="AI estimator returned an unparseable response"
        ) from exc


@router.post("/estimate-text", response_model=EstimatedNutritionResponse)
def estimate_meal_text(
    request: Request,
    body: EstimateTextRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> EstimatedNutritionResponse:
    with request.app.state.session_factory() as sess:
        _resolve_uid_or_404(sess, user_id)
    model = os.environ.get("WATCH_VLM_MODEL", "llama3.2-vision")
    return _call_vlm_endpoint(
        {
            "model": model,
            "stream": False,
            "format": "json",
            "messages": [
                {
                    "role": "user",
                    "content": (
                        "Estimate nutrition JSON {name, serving_size_label, kcal, protein_g, "
                        f"carbs_g, fat_g}} for: {body.text}"
                    ),
                }
            ],
        }
    )


@router.post("/estimate-photo", response_model=EstimatedNutritionResponse)
def estimate_meal_photo(
    request: Request,
    body: EstimatePhotoRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> EstimatedNutritionResponse:
    with request.app.state.session_factory() as sess:
        _resolve_uid_or_404(sess, user_id)
    model = os.environ.get("WATCH_VLM_MODEL", "llama3.2-vision")
    return _call_vlm_endpoint(
        {
            "model": model,
            "stream": False,
            "format": "json",
            "messages": [
                {
                    "role": "user",
                    "content": (
                        "Identify food/product and estimate nutrition JSON "
                        "{name, serving_size_label, kcal, protein_g, carbs_g, fat_g}. "
                        f"Hint: {body.hint}"
                    ),
                    "images": [body.image_base64],
                }
            ],
        }
    )


# ------------------------------------------------------------------
# Pending Meal Photos (Inbox, Image Upload/Serve, Multi-Angle Resolve)
# ------------------------------------------------------------------

_MAX_MEAL_PHOTO_BYTES = 5 * 1024 * 1024


class PendingMealPhotoDto(BaseModel):
    photo_id: int
    user_id: int
    client_uuid: str
    meal_group_uuid: str
    local_date: str
    captured_ts_utc: int
    meal_type: MealType
    notes: str = ""
    location_label: str | None = None
    latitude: float | None = None
    longitude: float | None = None
    maps_url: str | None = None
    status: Literal["pending", "logged", "dismissed"]
    meal_entry_client_uuid: str | None = None
    has_image: bool
    created_utc: int
    updated_utc: int


class PendingMealPhotoImageRequest(BaseModel):
    image_base64: str = Field(min_length=1)


class ResolvePendingMealPhotoRequest(BaseModel):
    meal_type: MealType | None = None
    local_date: str | None = None
    name: str = Field(min_length=1, max_length=200)
    serving_label: str = Field(default="1 serving", max_length=80)
    quantity_mult: float = Field(default=1.0, gt=0.0)
    kcal: float = Field(ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    notes: str = ""
    extra_client_uuids: list[str] = Field(default_factory=list)
    resolve_group: bool = True


def _meal_photos_dir(request: Request) -> Path:
    av_dir: Path = request.app.state.avatars_dir
    return av_dir.parent / "meal_photos"


def _validate_uuid(value: str) -> str:
    try:
        return str(uuid.UUID(value))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=f"Invalid UUID: {value}") from exc


def _meal_photo_file(request: Request, uid: int, client_uuid: str) -> Path:
    safe_uuid = _validate_uuid(client_uuid)
    root = _meal_photos_dir(request).resolve()
    target = (root / str(uid) / f"{safe_uuid}.jpg").resolve()
    if not target.is_relative_to(root):
        raise HTTPException(status_code=400, detail="Invalid photo path")
    return target


def _maps_url(lat: float | None, lon: float | None) -> str | None:
    if lat is not None and lon is not None:
        return f"https://maps.google.com/?q={lat},{lon}"
    return None


def _serialize_pending_photo(row: PendingMealPhoto) -> PendingMealPhotoDto:
    return PendingMealPhotoDto(
        photo_id=row.photo_id,
        user_id=row.user_id,
        client_uuid=row.client_uuid,
        meal_group_uuid=row.meal_group_uuid,
        local_date=row.local_date,
        captured_ts_utc=row.captured_ts_utc,
        meal_type=row.meal_type,  # type: ignore[arg-type]
        notes=row.notes,
        location_label=row.location_label,
        latitude=row.latitude,
        longitude=row.longitude,
        maps_url=_maps_url(row.latitude, row.longitude),
        status=row.status,  # type: ignore[arg-type]
        meal_entry_client_uuid=row.meal_entry_client_uuid,
        has_image=row.has_image,
        created_utc=row.created_utc,
        updated_utc=row.updated_utc,
    )


@router.get("/pending-photos", response_model=list[PendingMealPhotoDto])
def list_pending_meal_photos(
    request: Request,
    status: Annotated[Literal["pending", "logged", "dismissed", "all"], Query()] = "pending",
    user_id: Annotated[str | None, Query()] = None,
) -> list[PendingMealPhotoDto]:
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        stmt = select(PendingMealPhoto).where(
            PendingMealPhoto.user_id == uid,
            PendingMealPhoto.deleted_utc.is_(None),
        )
        if status != "all":
            stmt = stmt.where(PendingMealPhoto.status == status)
        rows = (
            sess.execute(
                stmt.order_by(
                    PendingMealPhoto.captured_ts_utc.asc(),
                    PendingMealPhoto.photo_id.asc(),
                )
            )
            .scalars()
            .all()
        )
        return [_serialize_pending_photo(r) for r in rows]


@router.post("/pending-photos/{client_uuid}/image", response_model=PendingMealPhotoDto)
async def upload_pending_meal_photo_image(
    request: Request,
    client_uuid: str,
    user_id: Annotated[str | None, Query()] = None,
) -> PendingMealPhotoDto:
    safe_uuid = _validate_uuid(client_uuid)
    content_type = request.headers.get("content-type", "").lower()
    if "application/json" in content_type:
        raw_json = await request.json()
        parsed = PendingMealPhotoImageRequest(**raw_json)
        try:
            raw_bytes = base64.b64decode(parsed.image_base64, validate=True)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail="Invalid base64 image payload") from exc
    else:
        raw_bytes = await request.body()

    if not raw_bytes or len(raw_bytes) > _MAX_MEAL_PHOTO_BYTES:
        raise HTTPException(status_code=400, detail="Image must be between 1 byte and 5 MiB")
    if not raw_bytes.startswith(b"\xff\xd8\xff"):
        raise HTTPException(status_code=400, detail="Only JPEG images are supported")

    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user_id)
        row = sess.execute(
            select(PendingMealPhoto).where(
                PendingMealPhoto.user_id == uid,
                PendingMealPhoto.client_uuid == safe_uuid,
                PendingMealPhoto.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail="Pending meal photo not found")

        target_path = _meal_photo_file(request, uid, safe_uuid)
        target_path.parent.mkdir(parents=True, exist_ok=True)
        target_path.write_bytes(raw_bytes)
        row.has_image = True
        row.updated_utc = now_utc
        sess.flush()
        return _serialize_pending_photo(row)


@router.get("/pending-photos/{client_uuid}/image")
def get_pending_meal_photo_image(
    request: Request,
    client_uuid: str,
    user_id: Annotated[str | None, Query()] = None,
) -> FileResponse:
    safe_uuid = _validate_uuid(client_uuid)
    with request.app.state.session_factory() as sess:
        uid = _resolve_uid_or_404(sess, user_id)
        row = sess.execute(
            select(PendingMealPhoto).where(
                PendingMealPhoto.user_id == uid,
                PendingMealPhoto.client_uuid == safe_uuid,
                PendingMealPhoto.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None or not row.has_image:
            raise HTTPException(status_code=404, detail="Meal photo image not found")

    target_path = _meal_photo_file(request, uid, safe_uuid)
    if not target_path.is_file():
        raise HTTPException(status_code=404, detail="Meal photo file missing on disk")
    return FileResponse(target_path, media_type="image/jpeg")


@router.post("/pending-photos/{client_uuid}/resolve", response_model=MealEntryDto)
def resolve_pending_meal_photo(
    request: Request,
    client_uuid: str,
    body: ResolvePendingMealPhotoRequest,
    user_id: Annotated[str | None, Query()] = None,
) -> MealEntryDto:
    safe_uuid = _validate_uuid(client_uuid)
    extra_uuids = [_validate_uuid(u) for u in body.extra_client_uuids]
    local_date_override = _validate_iso_date(body.local_date) if body.local_date else None
    repo = _get_repo(request)
    now_utc = int(time.time())

    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user_id)
        primary = sess.execute(
            select(PendingMealPhoto).where(
                PendingMealPhoto.user_id == uid,
                PendingMealPhoto.client_uuid == safe_uuid,
                PendingMealPhoto.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if primary is None:
            raise HTTPException(status_code=404, detail="Pending meal photo not found")

        target_photos: dict[str, PendingMealPhoto] = {primary.client_uuid: primary}
        if body.resolve_group:
            group_rows = (
                sess.execute(
                    select(PendingMealPhoto).where(
                        PendingMealPhoto.user_id == uid,
                        PendingMealPhoto.meal_group_uuid == primary.meal_group_uuid,
                        PendingMealPhoto.status == "pending",
                        PendingMealPhoto.deleted_utc.is_(None),
                    )
                )
                .scalars()
                .all()
            )
            for g in group_rows:
                target_photos[g.client_uuid] = g

        if extra_uuids:
            extra_rows = (
                sess.execute(
                    select(PendingMealPhoto).where(
                        PendingMealPhoto.user_id == uid,
                        PendingMealPhoto.client_uuid.in_(extra_uuids),
                        PendingMealPhoto.deleted_utc.is_(None),
                    )
                )
                .scalars()
                .all()
            )
            for e in extra_rows:
                target_photos[e.client_uuid] = e

        entry_uuid = str(uuid.uuid4())
        entry = MealEntry(
            user_id=uid,
            client_uuid=entry_uuid,
            local_date=local_date_override or primary.local_date,
            logged_ts_utc=primary.captured_ts_utc,
            meal_type=body.meal_type or primary.meal_type,
            food_item_id=None,
            name=body.name.strip(),
            quantity_mult=body.quantity_mult,
            serving_label=body.serving_label.strip() or "1 serving",
            kcal=float(body.kcal),
            protein_g=body.protein_g,
            carbs_g=body.carbs_g,
            fat_g=body.fat_g,
            fiber_g=body.fiber_g,
            sugar_g=body.sugar_g,
            sodium_mg=body.sodium_mg,
            alcohol_kcal=body.alcohol_kcal,
            source="vision_ai",
            notes=body.notes.strip() or primary.notes,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(entry)
        sess.flush()

        ordered_photos = sorted(
            target_photos.values(), key=lambda p: (p.captured_ts_utc, p.photo_id)
        )
        for p in ordered_photos:
            p.status = "logged"
            p.meal_entry_client_uuid = entry_uuid
            p.updated_utc = now_utc

        if (body.alcohol_kcal or 0.0) > 0:
            ensure_alcohol_daily_note_tag(
                sess,
                user_id=uid,
                local_date=entry.local_date,
                now_utc=now_utc,
            )

        p_uuids = [p.client_uuid for p in ordered_photos if p.has_image]
        lat = next(
            (
                p.latitude
                for p in ordered_photos
                if p.latitude is not None and p.longitude is not None
            ),
            None,
        )
        lon = next(
            (
                p.longitude
                for p in ordered_photos
                if p.latitude is not None and p.longitude is not None
            ),
            None,
        )
        return serialize_meal_entry(entry, photo_uuids=p_uuids, latitude=lat, longitude=lon)


@router.post("/pending-photos/{client_uuid}/dismiss", response_model=PendingMealPhotoDto)
def dismiss_pending_meal_photo(
    request: Request,
    client_uuid: str,
    user_id: Annotated[str | None, Query()] = None,
) -> PendingMealPhotoDto:
    safe_uuid = _validate_uuid(client_uuid)
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user_id)
        row = sess.execute(
            select(PendingMealPhoto).where(
                PendingMealPhoto.user_id == uid,
                PendingMealPhoto.client_uuid == safe_uuid,
                PendingMealPhoto.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail="Pending meal photo not found")
        row.status = "dismissed"
        row.updated_utc = now_utc
        sess.flush()
        return _serialize_pending_photo(row)


@router.delete("/pending-photos/{client_uuid}", response_model=DeleteResponse)
def delete_pending_meal_photo(
    request: Request,
    client_uuid: str,
    user_id: Annotated[str | None, Query()] = None,
) -> DeleteResponse:
    safe_uuid = _validate_uuid(client_uuid)
    repo = _get_repo(request)
    now_utc = int(time.time())
    with repo.session() as sess, sess.begin():
        uid = _resolve_uid_or_404(sess, user_id)
        row = sess.execute(
            select(PendingMealPhoto).where(
                PendingMealPhoto.user_id == uid,
                PendingMealPhoto.client_uuid == safe_uuid,
                PendingMealPhoto.deleted_utc.is_(None),
            )
        ).scalar_one_or_none()
        if row is None:
            raise HTTPException(status_code=404, detail="Pending meal photo not found")
        row.deleted_utc = now_utc
        row.updated_utc = now_utc
        row.has_image = False
        deleted_id = row.photo_id

    target_path = _meal_photo_file(request, uid, safe_uuid)
    if target_path.is_file():
        target_path.unlink(missing_ok=True)
    return DeleteResponse(id=deleted_id, deleted=True)

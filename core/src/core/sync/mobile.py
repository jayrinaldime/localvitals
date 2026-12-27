"""Offline-first bidirectional mobile sync protocol (Phone <-> Server).

Provides conflict-safe push/pull synchronization for:
- User-editable records (`daily_notes`, `body_weight_logs`, `body_height_logs`,
  `desired_device_configs`) using `client_uuid` / natural keys, `updated_utc` LWW,
  `deleted_utc` tombstones, and non-destructive field-level merge for `daily_notes`.
- Away-from-home watch telemetry pushed from Android BLE via idempotent `WatchRepository`
  upserts + automatic server-side Energy Score recomputation.
- Configurable rolling retention pulls (`30..1095` days) of daily rollups, Energy Scores,
  and intraday telemetry.
"""

from __future__ import annotations

import datetime as dt
import json
import time
from typing import Literal, TypeVar

from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.discovery import normalize_mac
from core.db.connection import get_sync_version_token
from core.db.models import (
    Activity15m,
    BatteryReading,
    BodyCompositionDetail,
    BodyHeightLog,
    BodyMeasurement,
    BodyMeasurementSession,
    BodyTapeCustomPart,
    BodyTapePreset,
    BodyWeightLog,
    DailyNote,
    DailyReadinessMetric,
    DesiredDeviceConfig,
    Device,
    DeviceAlarm,
    DeviceAssignment,
    DeviceConfig,
    EnergyScore5m,
    FoodItem,
    HeartRate1m,
    HeartRate5m,
    HRV30m,
    MealCombo,
    MealComboItem,
    MealEntry,
    MobileSyncClient,
    NutritionGoal,
    PendingMealPhoto,
    SkinTemperature1m,
    SleepRespiratoryRate,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncRun,
    User,
    WaterLog,
)
from core.db.repository import WatchRepository
from core.queries.body import serialize_composition_detail
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import BodyCompositionDetailsDto, DailyMetricRow, resolve_profile_units
from core.schemas import (
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    DailyReadinessMetricDTO,
    DeviceAlarmDTO,
    HeartRate1mDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    PointMeasurementDTO,
    SkinTemperature1mDTO,
    SleepRespiratoryRateDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
    Stress30mDTO,
)
from core.sync.mobile_workouts import (
    MobileWorkoutExerciseItem,
    MobileWorkoutHrSampleItem,
    MobileWorkoutPlanEntryItem,
    MobileWorkoutPlanItem,
    MobileWorkoutScheduleItem,
    MobileWorkoutSessionEntryItem,
    MobileWorkoutSessionItem,
    MobileWorkoutSetItem,
    WorkoutPullBundle,
    apply_workout_push,
    collect_workout_pull,
)

MOBILE_SYNC_SCHEMA_VERSION = 1


class _SyncModel(BaseModel):
    model_config = ConfigDict(extra="ignore")


# ------------------------------------------------------------------
# Sync Item Contracts
# ------------------------------------------------------------------


class MobileDailyNoteItem(_SyncModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    actual_sleep_start: str | None = None
    actual_sleep_end: str | None = None
    actual_sleep_quality: int | None = Field(default=None, ge=1, le=5)
    nap_windows_json: str | None = None
    tags_json: str | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyWeightItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    measured_ts_utc: int
    weight_kg: float = Field(gt=0.0, le=500.0)
    bmi: float | None = Field(default=None, gt=0.0, le=100.0)
    body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    source: Literal["manual", "ble_scale", "import"] = "manual"
    source_device_mac: str | None = None
    scale_slot_index: int | None = Field(default=None, ge=1, le=4)
    composition: BodyCompositionDetailsDto | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyHeightItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    measured_ts_utc: int
    height_cm: float = Field(gt=0.0, le=300.0)
    source: Literal["manual", "import"] = "manual"
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyMeasurementSessionItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    measured_ts_utc: int
    source: Literal["ble_tape_measure", "manual"] = "manual"
    source_device_mac: str | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileBodyMeasurementItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    session_client_uuid: str = Field(min_length=8, max_length=36)
    part_key: str = Field(min_length=1, max_length=32)
    value_cm: float = Field(gt=0.0, le=500.0)
    source: Literal["ble_tape_measure", "manual"] = "manual"
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileTapeCustomPartItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    slot_key: Literal["custom_1", "custom_2", "custom_3", "custom_4", "custom_5", "custom_6"]
    label: str = Field(min_length=1, max_length=64)
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileTapePresetItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=64)
    part_keys: list[str] = Field(default_factory=list)
    sort_order: int = 0
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileDesiredConfigItem(_SyncModel):
    device_mac: str = Field(min_length=4, max_length=32)
    config_key: str = Field(min_length=1, max_length=64)
    config_json: str
    updated_utc: int
    applied_utc: int | None = None
    deleted_utc: int | None = None


class MobileFoodItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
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
    source: Literal["manual", "open_food_facts", "ocr", "vision_ai"] = "manual"
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileMealComboItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    name: str = Field(min_length=1, max_length=200)
    default_meal_type: (
        Literal["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"] | None
    ) = None
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileMealComboEntryItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    combo_client_uuid: str = Field(min_length=8, max_length=36)
    food_client_uuid: str = Field(min_length=8, max_length=36)
    quantity_mult: float = Field(gt=0.0)
    sort_order: int = 0
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileNutritionGoalItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    goal_type: Literal["fat_loss", "lean_bulk", "recomp", "maintenance", "performance"] = (
        "maintenance"
    )
    target_rate_kg_per_week: float = 0.0
    target_body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    target_kcal: float = Field(gt=0.0)
    target_protein_g: float = Field(ge=0.0)
    target_carbs_g: float | None = Field(default=None, ge=0.0)
    target_fat_g: float | None = Field(default=None, ge=0.0)
    workout_eatback_pct: int = Field(default=0, ge=0, le=100)
    water_goal_ml: int = Field(default=2000, gt=0)
    is_active: bool = True
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileMealEntryItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    logged_ts_utc: int
    meal_type: Literal["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"] = (
        "snack"
    )
    food_client_uuid: str | None = None
    name: str = Field(min_length=1, max_length=200)
    quantity_mult: float = Field(gt=0.0)
    serving_label: str = "1 serving"
    kcal: float = Field(ge=0.0)
    protein_g: float | None = Field(default=None, ge=0.0)
    carbs_g: float | None = Field(default=None, ge=0.0)
    fat_g: float | None = Field(default=None, ge=0.0)
    fiber_g: float | None = Field(default=None, ge=0.0)
    sugar_g: float | None = Field(default=None, ge=0.0)
    sodium_mg: float | None = Field(default=None, ge=0.0)
    alcohol_kcal: float | None = Field(default=None, ge=0.0)
    source: Literal["manual", "open_food_facts", "ocr", "vision_ai"] = "manual"
    notes: str = ""
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileWaterLogItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    logged_ts_utc: int
    amount_ml: int = Field(gt=0, le=10000)
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobilePendingMealPhotoItem(_SyncModel):
    client_uuid: str = Field(min_length=8, max_length=36)
    meal_group_uuid: str = Field(min_length=8, max_length=36)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    captured_ts_utc: int
    meal_type: Literal["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"] = (
        "snack"
    )
    notes: str = ""
    location_label: str | None = Field(default=None, max_length=200)
    latitude: float | None = Field(default=None, ge=-90.0, le=90.0)
    longitude: float | None = Field(default=None, ge=-180.0, le=180.0)
    status: Literal["pending", "logged", "dismissed"] = "pending"
    meal_entry_client_uuid: str | None = Field(default=None, max_length=36)
    has_image: bool = False
    created_utc: int
    updated_utc: int
    deleted_utc: int | None = None


class MobileDeviceConfigItem(_SyncModel):
    device_mac: str
    config_key: str
    config_json: str
    raw_hex: str | None = None
    updated_utc: int


class MobileTelemetryPush(_SyncModel):
    source_device_mac: str = Field(min_length=4, max_length=32)
    tz_offset_min: int = Field(default=0, ge=-720, le=840)
    heart_rate_5m: list[HeartRate5mDTO] = Field(default_factory=list)
    activity_15m: list[Activity15mDTO] = Field(default_factory=list)
    daily_activity_summary: list[DailyActivitySummaryDTO] = Field(default_factory=list)
    spo2_hourly: list[SpO2HourlyDTO] = Field(default_factory=list)
    stress_30m: list[Stress30mDTO] = Field(default_factory=list)
    hrv_30m: list[HRV30mDTO] = Field(default_factory=list)
    sleep_sessions: list[SleepSessionDTO] = Field(default_factory=list)
    point_measurements: list[PointMeasurementDTO] = Field(default_factory=list)
    battery_readings: list[BatteryReadingDTO] = Field(default_factory=list)
    device_configs: list[MobileDeviceConfigItem] = Field(default_factory=list)
    heart_rate_1m: list[HeartRate1mDTO] = Field(default_factory=list)
    skin_temperature_1m: list[SkinTemperature1mDTO] = Field(default_factory=list)
    sleep_respiratory_rate: list[SleepRespiratoryRateDTO] = Field(default_factory=list)
    daily_readiness_metrics: list[DailyReadinessMetricDTO] = Field(default_factory=list)
    device_alarms: list[DeviceAlarmDTO] = Field(default_factory=list)


class MobileSyncPushRequest(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    client_id: str = Field(min_length=3, max_length=64)
    device_label: str | None = Field(default=None, max_length=128)
    app_version: str | None = Field(default=None, max_length=64)
    daily_notes: list[MobileDailyNoteItem] = Field(default_factory=list)
    body_weight_logs: list[MobileBodyWeightItem] = Field(default_factory=list)
    body_height_logs: list[MobileBodyHeightItem] = Field(default_factory=list)
    body_measurement_sessions: list[MobileBodyMeasurementSessionItem] = Field(default_factory=list)
    body_measurements: list[MobileBodyMeasurementItem] = Field(default_factory=list)
    body_tape_custom_parts: list[MobileTapeCustomPartItem] = Field(default_factory=list)
    body_tape_presets: list[MobileTapePresetItem] = Field(default_factory=list)
    desired_device_configs: list[MobileDesiredConfigItem] = Field(default_factory=list)
    food_items: list[MobileFoodItem] = Field(default_factory=list)
    meal_combos: list[MobileMealComboItem] = Field(default_factory=list)
    meal_combo_items: list[MobileMealComboEntryItem] = Field(default_factory=list)
    nutrition_goals: list[MobileNutritionGoalItem] = Field(default_factory=list)
    meal_entries: list[MobileMealEntryItem] = Field(default_factory=list)
    water_logs: list[MobileWaterLogItem] = Field(default_factory=list)
    pending_meal_photos: list[MobilePendingMealPhotoItem] = Field(default_factory=list)
    workout_exercises: list[MobileWorkoutExerciseItem] = Field(default_factory=list)
    workout_plans: list[MobileWorkoutPlanItem] = Field(default_factory=list)
    workout_plan_items: list[MobileWorkoutPlanEntryItem] = Field(default_factory=list)
    workout_schedule: list[MobileWorkoutScheduleItem] = Field(default_factory=list)
    workout_sessions: list[MobileWorkoutSessionItem] = Field(default_factory=list)
    workout_session_items: list[MobileWorkoutSessionEntryItem] = Field(default_factory=list)
    workout_sets: list[MobileWorkoutSetItem] = Field(default_factory=list)
    workout_hr_samples: list[MobileWorkoutHrSampleItem] = Field(default_factory=list)
    telemetry: MobileTelemetryPush | None = None


class MobileSyncPushResponse(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    server_utc: int
    sync_version: str
    accepted_counts: dict[str, int]
    conflicts_resolved: int
    energy_dates_recomputed: list[str]


class MobileAssignedWatch(_SyncModel):
    device_mac: str
    name: str | None = None
    label: str | None = None
    firmware_rev: str | None = None
    hardware_rev: str | None = None
    driver_id: str | None = None
    config_schema_json: str | None = None
    sync_interval_minutes: int | None = None
    priority: int = 100
    last_sync_utc: int | None = None


class MobileProfileSnapshot(_SyncModel):
    user_id: int
    slug: str
    display_name: str
    timezone: str
    unit_system: str
    weight_unit: str = "kg"
    height_unit: str = "cm"
    tape_unit: str = "cm"
    birth_year: int | None = None
    birth_date: str | None = None
    sex: str | None = None
    height_cm: float | None = None
    avatar_updated_utc: int | None = None
    assigned_watches: list[MobileAssignedWatch] = Field(default_factory=list)


class MobileEnergyScoreItem(_SyncModel):
    local_date: str
    slot_index: int
    score: int
    delta: float
    driver: str
    computed_utc: int


class MobileHeartRateItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    bpm: int


class MobileActivityItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    steps: int
    calories: int
    distance_m: int


class MobileSpO2Item(_SyncModel):
    source_device_mac: str
    local_date: str
    hour_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    min_spo2: int
    max_spo2: int


class MobileStressItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    stress_value: int


class MobileHRVItem(_SyncModel):
    source_device_mac: str
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    hrv_ms: int


class MobileSleepSegmentItem(_SyncModel):
    seq_index: int
    stage: str
    raw_stage_code: int
    start_ts_utc: int
    duration_min: int


class MobileSleepSessionItem(_SyncModel):
    source_device_mac: str
    local_date: str
    is_nap: bool
    start_ts_utc: int
    end_ts_utc: int
    tz_offset_min: int
    total_min: int
    deep_min: int
    light_min: int
    rem_min: int
    awake_min: int
    segments: list[MobileSleepSegmentItem] = Field(default_factory=list)


class MobileBatteryItem(_SyncModel):
    device_mac: str
    recorded_ts_utc: int
    level_pct: int
    is_charging: bool
    source: str


class MobileSyncPullResponse(_SyncModel):
    schema_version: int = MOBILE_SYNC_SCHEMA_VERSION
    server_utc: int
    sync_version: str
    retention_days: int
    since_utc: int
    has_more: bool = False
    next_cursor: str | None = None
    profile: MobileProfileSnapshot
    daily_notes: list[MobileDailyNoteItem] = Field(default_factory=list)
    body_weight_logs: list[MobileBodyWeightItem] = Field(default_factory=list)
    body_height_logs: list[MobileBodyHeightItem] = Field(default_factory=list)
    body_measurement_sessions: list[MobileBodyMeasurementSessionItem] = Field(default_factory=list)
    body_measurements: list[MobileBodyMeasurementItem] = Field(default_factory=list)
    body_tape_custom_parts: list[MobileTapeCustomPartItem] = Field(default_factory=list)
    body_tape_presets: list[MobileTapePresetItem] = Field(default_factory=list)
    desired_device_configs: list[MobileDesiredConfigItem] = Field(default_factory=list)
    device_configs: list[MobileDeviceConfigItem] = Field(default_factory=list)
    food_items: list[MobileFoodItem] = Field(default_factory=list)
    meal_combos: list[MobileMealComboItem] = Field(default_factory=list)
    meal_combo_items: list[MobileMealComboEntryItem] = Field(default_factory=list)
    nutrition_goals: list[MobileNutritionGoalItem] = Field(default_factory=list)
    meal_entries: list[MobileMealEntryItem] = Field(default_factory=list)
    water_logs: list[MobileWaterLogItem] = Field(default_factory=list)
    pending_meal_photos: list[MobilePendingMealPhotoItem] = Field(default_factory=list)
    workout_exercises: list[MobileWorkoutExerciseItem] = Field(default_factory=list)
    workout_plans: list[MobileWorkoutPlanItem] = Field(default_factory=list)
    workout_plan_items: list[MobileWorkoutPlanEntryItem] = Field(default_factory=list)
    workout_schedule: list[MobileWorkoutScheduleItem] = Field(default_factory=list)
    workout_sessions: list[MobileWorkoutSessionItem] = Field(default_factory=list)
    workout_session_items: list[MobileWorkoutSessionEntryItem] = Field(default_factory=list)
    workout_sets: list[MobileWorkoutSetItem] = Field(default_factory=list)
    workout_hr_samples: list[MobileWorkoutHrSampleItem] = Field(default_factory=list)
    daily_rollups: list[DailyMetricRow] = Field(default_factory=list)
    energy_scores_5m: list[MobileEnergyScoreItem] = Field(default_factory=list)
    heart_rate_5m: list[MobileHeartRateItem] = Field(default_factory=list)
    activity_15m: list[MobileActivityItem] = Field(default_factory=list)
    spo2_hourly: list[MobileSpO2Item] = Field(default_factory=list)
    stress_30m: list[MobileStressItem] = Field(default_factory=list)
    hrv_30m: list[MobileHRVItem] = Field(default_factory=list)
    sleep_sessions: list[MobileSleepSessionItem] = Field(default_factory=list)
    battery_readings: list[MobileBatteryItem] = Field(default_factory=list)
    heart_rate_1m: list[HeartRate1mDTO] = Field(default_factory=list)
    skin_temperature_1m: list[SkinTemperature1mDTO] = Field(default_factory=list)
    sleep_respiratory_rate: list[SleepRespiratoryRateDTO] = Field(default_factory=list)
    daily_readiness_metrics: list[DailyReadinessMetricDTO] = Field(default_factory=list)
    device_alarms: list[DeviceAlarmDTO] = Field(default_factory=list)


# ------------------------------------------------------------------
# Helpers
# ------------------------------------------------------------------


def _touch_client(
    sess: Session,
    *,
    client_id: str,
    user_id: int,
    device_label: str | None,
    app_version: str | None,
    now_utc: int,
    is_push: bool,
) -> None:
    row = sess.get(MobileSyncClient, client_id)
    if row is None:
        row = MobileSyncClient(
            client_id=client_id,
            user_id=user_id,
            device_label=device_label,
            app_version=app_version,
            last_push_utc=now_utc if is_push else None,
            last_pull_utc=None if is_push else now_utc,
            created_utc=now_utc,
            updated_utc=now_utc,
        )
        sess.add(row)
    else:
        row.user_id = user_id
        if device_label is not None:
            row.device_label = device_label
        if app_version is not None:
            row.app_version = app_version
        if is_push:
            row.last_push_utc = now_utc
        else:
            row.last_pull_utc = now_utc
        row.updated_utc = now_utc


_T = TypeVar("_T")


def _merge_nullable(
    existing_val: _T | None,
    incoming_val: _T | None,
    incoming_is_newer: bool,
) -> tuple[_T | None, bool]:
    """Non-destructive field merge: keep single non-null side, else newest updated_utc wins."""
    if existing_val is None:
        return incoming_val, False
    if incoming_val is None:
        return existing_val, False
    if existing_val == incoming_val:
        return existing_val, False
    return (incoming_val if incoming_is_newer else existing_val), True


def _merge_daily_note(existing: DailyNote, incoming: MobileDailyNoteItem) -> int:
    """Merge an incoming mobile note into an existing server row; returns conflict count."""
    conflicts = 0
    incoming_is_newer = incoming.updated_utc >= existing.updated_utc

    if incoming.deleted_utc is not None:
        if incoming.updated_utc >= existing.updated_utc:
            existing.deleted_utc = incoming.deleted_utc
            existing.updated_utc = incoming.updated_utc
        else:
            conflicts += 1
        return conflicts

    if existing.deleted_utc is not None:
        if incoming.updated_utc > existing.deleted_utc:
            existing.actual_sleep_start = incoming.actual_sleep_start
            existing.actual_sleep_end = incoming.actual_sleep_end
            existing.actual_sleep_quality = incoming.actual_sleep_quality
            existing.nap_windows_json = incoming.nap_windows_json
            existing.tags_json = incoming.tags_json
            existing.notes = incoming.notes.strip()
            existing.deleted_utc = None
            existing.updated_utc = incoming.updated_utc
        else:
            conflicts += 1
        return conflicts

    for attr in (
        "actual_sleep_start",
        "actual_sleep_end",
        "actual_sleep_quality",
        "nap_windows_json",
        "tags_json",
    ):
        merged, conflicted = _merge_nullable(
            getattr(existing, attr),
            getattr(incoming, attr),
            incoming_is_newer,
        )
        setattr(existing, attr, merged)
        if conflicted:
            conflicts += 1

    in_notes = incoming.notes.strip()
    ex_notes = existing.notes.strip()
    if not ex_notes and in_notes:
        existing.notes = in_notes
    elif ex_notes and in_notes and ex_notes != in_notes:
        if incoming_is_newer:
            existing.notes = in_notes
        conflicts += 1

    existing.updated_utc = max(existing.updated_utc, incoming.updated_utc)
    return conflicts


def ensure_alcohol_daily_note_tag(
    sess: Session,
    *,
    user_id: int,
    local_date: str,
    now_utc: int,
) -> None:
    """Idempotently append 'alcohol' to daily_notes.tags_json for the given date."""
    note = sess.get(DailyNote, (user_id, local_date))
    if note is None:
        sess.add(
            DailyNote(
                user_id=user_id,
                local_date=local_date,
                tags_json=json.dumps(["alcohol"]),
                notes="",
                created_utc=now_utc,
                updated_utc=now_utc,
            )
        )
        return
    if note.deleted_utc is not None:
        return
    tags: list[str] = []
    if note.tags_json:
        try:
            parsed = json.loads(note.tags_json)
            if isinstance(parsed, list):
                tags = [str(t) for t in parsed]
        except ValueError:
            tags = []
    if "alcohol" not in {t.lower() for t in tags}:
        tags.append("alcohol")
        note.tags_json = json.dumps(tags)
        note.updated_utc = max(note.updated_utc, now_utc)


# ------------------------------------------------------------------
# Push & Pull Execution
# ------------------------------------------------------------------


def apply_mobile_push(
    repo: WatchRepository,
    user_id: int,
    payload: MobileSyncPushRequest,
    *,
    now_utc: int | None = None,
) -> MobileSyncPushResponse:
    """Apply a mobile push batch atomically and recompute Energy Score for affected dates."""
    server_utc = now_utc if now_utc is not None else int(time.time())
    accepted: dict[str, int] = {
        "daily_notes": 0,
        "body_weight_logs": 0,
        "body_height_logs": 0,
        "body_measurement_sessions": 0,
        "body_measurements": 0,
        "body_tape_custom_parts": 0,
        "body_tape_presets": 0,
        "desired_device_configs": 0,
        "food_items": 0,
        "meal_combos": 0,
        "meal_combo_items": 0,
        "nutrition_goals": 0,
        "meal_entries": 0,
        "water_logs": 0,
        "pending_meal_photos": 0,
        "workout_exercises": 0,
        "workout_plans": 0,
        "workout_plan_items": 0,
        "workout_schedule": 0,
        "workout_sessions": 0,
        "workout_session_items": 0,
        "workout_sets": 0,
        "workout_hr_samples": 0,
        "telemetry_rows": 0,
    }
    conflicts = 0
    height_changed = False

    with repo.session() as sess, sess.begin():
        # 1. Daily Notes (LWW + non-destructive field merge)
        for item in payload.daily_notes:
            existing_note = sess.get(DailyNote, (user_id, item.local_date))
            if existing_note is None:
                sess.add(
                    DailyNote(
                        user_id=user_id,
                        local_date=item.local_date,
                        actual_sleep_start=item.actual_sleep_start,
                        actual_sleep_end=item.actual_sleep_end,
                        actual_sleep_quality=item.actual_sleep_quality,
                        nap_windows_json=item.nap_windows_json,
                        tags_json=item.tags_json,
                        notes=item.notes.strip(),
                        created_utc=item.created_utc,
                        updated_utc=item.updated_utc,
                        deleted_utc=item.deleted_utc,
                    )
                )
                accepted["daily_notes"] += 1
            else:
                conflicts += _merge_daily_note(existing_note, item)
                accepted["daily_notes"] += 1

        # 2. Body Weight Logs (keyed by user_id + client_uuid, LWW + tombstones)
        for w_item in payload.body_weight_logs:
            existing_w = sess.execute(
                select(BodyWeightLog).where(
                    BodyWeightLog.user_id == user_id,
                    BodyWeightLog.client_uuid == w_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_w is None:
                sess.add(
                    BodyWeightLog(
                        user_id=user_id,
                        client_uuid=w_item.client_uuid,
                        local_date=w_item.local_date,
                        measured_ts_utc=w_item.measured_ts_utc,
                        weight_kg=round(float(w_item.weight_kg), 3),
                        body_fat_pct=(
                            round(float(w_item.body_fat_pct), 2)
                            if w_item.body_fat_pct is not None
                            else None
                        ),
                        source=w_item.source,
                        notes=w_item.notes.strip(),
                        created_utc=w_item.created_utc,
                        updated_utc=w_item.updated_utc,
                        deleted_utc=w_item.deleted_utc,
                    )
                )
                accepted["body_weight_logs"] += 1
            elif w_item.updated_utc >= existing_w.updated_utc:
                existing_w.local_date = w_item.local_date
                existing_w.measured_ts_utc = w_item.measured_ts_utc
                existing_w.weight_kg = round(float(w_item.weight_kg), 3)
                existing_w.body_fat_pct = (
                    round(float(w_item.body_fat_pct), 2)
                    if w_item.body_fat_pct is not None
                    else None
                )
                existing_w.source = w_item.source
                existing_w.notes = w_item.notes.strip()
                existing_w.updated_utc = w_item.updated_utc
                existing_w.deleted_utc = w_item.deleted_utc
                accepted["body_weight_logs"] += 1
            else:
                conflicts += 1

        # 3. Body Height Logs (keyed by user_id + client_uuid, LWW + tombstones)
        for h_item in payload.body_height_logs:
            existing_h = sess.execute(
                select(BodyHeightLog).where(
                    BodyHeightLog.user_id == user_id,
                    BodyHeightLog.client_uuid == h_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_h is None:
                sess.add(
                    BodyHeightLog(
                        user_id=user_id,
                        client_uuid=h_item.client_uuid,
                        local_date=h_item.local_date,
                        measured_ts_utc=h_item.measured_ts_utc,
                        height_cm=round(float(h_item.height_cm), 2),
                        source=h_item.source,
                        notes=h_item.notes.strip(),
                        created_utc=h_item.created_utc,
                        updated_utc=h_item.updated_utc,
                        deleted_utc=h_item.deleted_utc,
                    )
                )
                accepted["body_height_logs"] += 1
                height_changed = True
            elif h_item.updated_utc >= existing_h.updated_utc:
                existing_h.local_date = h_item.local_date
                existing_h.measured_ts_utc = h_item.measured_ts_utc
                existing_h.height_cm = round(float(h_item.height_cm), 2)
                existing_h.source = h_item.source
                existing_h.notes = h_item.notes.strip()
                existing_h.updated_utc = h_item.updated_utc
                existing_h.deleted_utc = h_item.deleted_utc
                accepted["body_height_logs"] += 1
                height_changed = True
            else:
                conflicts += 1

        if height_changed:
            sess.flush()
            repo._sync_user_latest_height(sess, user_id, server_utc)

        # 3b. Body Measurement Sessions (keyed by user_id + client_uuid, LWW + tombstones)
        for s_item in payload.body_measurement_sessions:
            existing_s = sess.execute(
                select(BodyMeasurementSession).where(
                    BodyMeasurementSession.user_id == user_id,
                    BodyMeasurementSession.client_uuid == s_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_s is None:
                sess.add(
                    BodyMeasurementSession(
                        user_id=user_id,
                        client_uuid=s_item.client_uuid,
                        local_date=s_item.local_date,
                        measured_ts_utc=s_item.measured_ts_utc,
                        source=s_item.source,
                        source_device_mac=s_item.source_device_mac,
                        notes=s_item.notes.strip(),
                        created_utc=s_item.created_utc,
                        updated_utc=s_item.updated_utc,
                        deleted_utc=s_item.deleted_utc,
                    )
                )
                accepted["body_measurement_sessions"] += 1
            elif s_item.updated_utc >= existing_s.updated_utc:
                existing_s.local_date = s_item.local_date
                existing_s.measured_ts_utc = s_item.measured_ts_utc
                existing_s.source = s_item.source
                existing_s.source_device_mac = s_item.source_device_mac
                existing_s.notes = s_item.notes.strip()
                existing_s.updated_utc = s_item.updated_utc
                existing_s.deleted_utc = s_item.deleted_utc
                accepted["body_measurement_sessions"] += 1
            else:
                conflicts += 1

        # 3c. Body Measurements (keyed by user_id + client_uuid, LWW + tombstones)
        for bm_item in payload.body_measurements:
            existing_bm = sess.execute(
                select(BodyMeasurement).where(
                    BodyMeasurement.user_id == user_id,
                    BodyMeasurement.client_uuid == bm_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_bm is None:
                sess.add(
                    BodyMeasurement(
                        user_id=user_id,
                        client_uuid=bm_item.client_uuid,
                        session_client_uuid=bm_item.session_client_uuid,
                        part_key=bm_item.part_key,
                        value_cm=round(float(bm_item.value_cm), 2),
                        source=bm_item.source,
                        created_utc=bm_item.created_utc,
                        updated_utc=bm_item.updated_utc,
                        deleted_utc=bm_item.deleted_utc,
                    )
                )
                accepted["body_measurements"] += 1
            elif bm_item.updated_utc >= existing_bm.updated_utc:
                existing_bm.session_client_uuid = bm_item.session_client_uuid
                existing_bm.part_key = bm_item.part_key
                existing_bm.value_cm = round(float(bm_item.value_cm), 2)
                existing_bm.source = bm_item.source
                existing_bm.updated_utc = bm_item.updated_utc
                existing_bm.deleted_utc = bm_item.deleted_utc
                accepted["body_measurements"] += 1
            else:
                conflicts += 1

        # 3d. Body Tape Custom Parts (keyed by user_id + slot_key / client_uuid, LWW + tombstones)
        for cp_item in payload.body_tape_custom_parts:
            existing_cp = sess.execute(
                select(BodyTapeCustomPart).where(
                    BodyTapeCustomPart.user_id == user_id,
                    BodyTapeCustomPart.slot_key == cp_item.slot_key,
                )
            ).scalar_one_or_none()
            if existing_cp is None:
                sess.add(
                    BodyTapeCustomPart(
                        user_id=user_id,
                        client_uuid=cp_item.client_uuid,
                        slot_key=cp_item.slot_key,
                        label=cp_item.label.strip(),
                        created_utc=cp_item.created_utc,
                        updated_utc=cp_item.updated_utc,
                        deleted_utc=cp_item.deleted_utc,
                    )
                )
                accepted["body_tape_custom_parts"] += 1
            elif cp_item.updated_utc >= existing_cp.updated_utc:
                existing_cp.client_uuid = cp_item.client_uuid
                existing_cp.label = cp_item.label.strip()
                existing_cp.updated_utc = cp_item.updated_utc
                existing_cp.deleted_utc = cp_item.deleted_utc
                accepted["body_tape_custom_parts"] += 1
            else:
                conflicts += 1

        # 3e. Body Tape Presets (keyed by user_id + client_uuid, LWW + tombstones)
        for pr_item in payload.body_tape_presets:
            existing_pr = sess.execute(
                select(BodyTapePreset).where(
                    BodyTapePreset.user_id == user_id,
                    BodyTapePreset.client_uuid == pr_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_pr is None:
                sess.add(
                    BodyTapePreset(
                        user_id=user_id,
                        client_uuid=pr_item.client_uuid,
                        name=pr_item.name.strip(),
                        part_keys_json=json.dumps(pr_item.part_keys),
                        sort_order=pr_item.sort_order,
                        created_utc=pr_item.created_utc,
                        updated_utc=pr_item.updated_utc,
                        deleted_utc=pr_item.deleted_utc,
                    )
                )
                accepted["body_tape_presets"] += 1
            elif pr_item.updated_utc >= existing_pr.updated_utc:
                existing_pr.name = pr_item.name.strip()
                existing_pr.part_keys_json = json.dumps(pr_item.part_keys)
                existing_pr.sort_order = pr_item.sort_order
                existing_pr.updated_utc = pr_item.updated_utc
                existing_pr.deleted_utc = pr_item.deleted_utc
                accepted["body_tape_presets"] += 1
            else:
                conflicts += 1

        # 4. Desired Device Configs (only for watches actively assigned to this user)
        active_macs = set(
            sess.scalars(
                select(DeviceAssignment.device_mac).where(
                    DeviceAssignment.user_id == user_id,
                    DeviceAssignment.is_active == 1,
                )
            ).all()
        )
        for cfg in payload.desired_device_configs:
            mac = normalize_mac(cfg.device_mac)
            if mac not in active_macs:
                continue
            existing_cfg = sess.get(DesiredDeviceConfig, (mac, cfg.config_key))
            if existing_cfg is None:
                sess.add(
                    DesiredDeviceConfig(
                        device_mac=mac,
                        config_key=cfg.config_key,
                        config_json=cfg.config_json,
                        updated_utc=cfg.updated_utc,
                        applied_utc=cfg.applied_utc,
                        deleted_utc=cfg.deleted_utc,
                    )
                )
                accepted["desired_device_configs"] += 1
            elif cfg.updated_utc >= existing_cfg.updated_utc:
                existing_cfg.config_json = cfg.config_json
                existing_cfg.updated_utc = cfg.updated_utc
                existing_cfg.deleted_utc = cfg.deleted_utc
                accepted["desired_device_configs"] += 1
            else:
                conflicts += 1

        # 4b. Diet: Food Items (keyed by user_id + client_uuid, LWW + tombstones)
        food_uuid_to_id: dict[str, int] = {}
        for f_item in payload.food_items:
            existing_f = sess.execute(
                select(FoodItem).where(
                    FoodItem.user_id == user_id,
                    FoodItem.client_uuid == f_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_f is None:
                new_f = FoodItem(
                    user_id=user_id,
                    client_uuid=f_item.client_uuid,
                    name=f_item.name.strip(),
                    brand=f_item.brand.strip(),
                    barcode=f_item.barcode,
                    serving_size_label=f_item.serving_size_label.strip() or "1 serving",
                    serving_grams=f_item.serving_grams,
                    kcal=float(f_item.kcal),
                    protein_g=f_item.protein_g,
                    carbs_g=f_item.carbs_g,
                    fat_g=f_item.fat_g,
                    fiber_g=f_item.fiber_g,
                    sugar_g=f_item.sugar_g,
                    sodium_mg=f_item.sodium_mg,
                    alcohol_kcal=f_item.alcohol_kcal,
                    is_favorite=1 if f_item.is_favorite else 0,
                    source=f_item.source,
                    created_utc=f_item.created_utc,
                    updated_utc=f_item.updated_utc,
                    deleted_utc=f_item.deleted_utc,
                )
                sess.add(new_f)
                sess.flush()
                food_uuid_to_id[f_item.client_uuid] = new_f.food_id
                accepted["food_items"] += 1
            else:
                food_uuid_to_id[f_item.client_uuid] = existing_f.food_id
                if f_item.updated_utc >= existing_f.updated_utc:
                    existing_f.name = f_item.name.strip()
                    existing_f.brand = f_item.brand.strip()
                    existing_f.barcode = f_item.barcode
                    existing_f.serving_size_label = f_item.serving_size_label.strip() or "1 serving"
                    existing_f.serving_grams = f_item.serving_grams
                    existing_f.kcal = float(f_item.kcal)
                    existing_f.protein_g = f_item.protein_g
                    existing_f.carbs_g = f_item.carbs_g
                    existing_f.fat_g = f_item.fat_g
                    existing_f.fiber_g = f_item.fiber_g
                    existing_f.sugar_g = f_item.sugar_g
                    existing_f.sodium_mg = f_item.sodium_mg
                    existing_f.alcohol_kcal = f_item.alcohol_kcal
                    existing_f.is_favorite = 1 if f_item.is_favorite else 0
                    existing_f.source = f_item.source
                    existing_f.updated_utc = f_item.updated_utc
                    existing_f.deleted_utc = f_item.deleted_utc
                    accepted["food_items"] += 1
                else:
                    conflicts += 1

        # 4c. Diet: Meal Combos
        combo_uuid_to_id: dict[str, int] = {}
        for c_item in payload.meal_combos:
            existing_c = sess.execute(
                select(MealCombo).where(
                    MealCombo.user_id == user_id,
                    MealCombo.client_uuid == c_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_c is None:
                new_c = MealCombo(
                    user_id=user_id,
                    client_uuid=c_item.client_uuid,
                    name=c_item.name.strip(),
                    default_meal_type=c_item.default_meal_type,
                    notes=c_item.notes.strip(),
                    created_utc=c_item.created_utc,
                    updated_utc=c_item.updated_utc,
                    deleted_utc=c_item.deleted_utc,
                )
                sess.add(new_c)
                sess.flush()
                combo_uuid_to_id[c_item.client_uuid] = new_c.combo_id
                accepted["meal_combos"] += 1
            else:
                combo_uuid_to_id[c_item.client_uuid] = existing_c.combo_id
                if c_item.updated_utc >= existing_c.updated_utc:
                    existing_c.name = c_item.name.strip()
                    existing_c.default_meal_type = c_item.default_meal_type
                    existing_c.notes = c_item.notes.strip()
                    existing_c.updated_utc = c_item.updated_utc
                    existing_c.deleted_utc = c_item.deleted_utc
                    accepted["meal_combos"] += 1
                else:
                    conflicts += 1

        def _resolve_food_id(food_uuid: str | None) -> int | None:
            if not food_uuid:
                return None
            if food_uuid in food_uuid_to_id:
                return food_uuid_to_id[food_uuid]
            found = sess.execute(
                select(FoodItem.food_id).where(
                    FoodItem.user_id == user_id,
                    FoodItem.client_uuid == food_uuid,
                )
            ).scalar_one_or_none()
            if found is not None:
                food_uuid_to_id[food_uuid] = int(found)
                return int(found)
            return None

        def _resolve_combo_id(combo_uuid: str) -> int | None:
            if combo_uuid in combo_uuid_to_id:
                return combo_uuid_to_id[combo_uuid]
            found = sess.execute(
                select(MealCombo.combo_id).where(
                    MealCombo.user_id == user_id,
                    MealCombo.client_uuid == combo_uuid,
                )
            ).scalar_one_or_none()
            if found is not None:
                combo_uuid_to_id[combo_uuid] = int(found)
                return int(found)
            return None

        # 4d. Diet: Meal Combo Items
        for ci_item in payload.meal_combo_items:
            cid = _resolve_combo_id(ci_item.combo_client_uuid)
            fid = _resolve_food_id(ci_item.food_client_uuid)
            if cid is None or fid is None:
                continue
            existing_ci = sess.execute(
                select(MealComboItem).where(
                    MealComboItem.user_id == user_id,
                    MealComboItem.client_uuid == ci_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_ci is None:
                sess.add(
                    MealComboItem(
                        user_id=user_id,
                        client_uuid=ci_item.client_uuid,
                        combo_id=cid,
                        food_item_id=fid,
                        quantity_mult=ci_item.quantity_mult,
                        sort_order=ci_item.sort_order,
                        created_utc=ci_item.created_utc,
                        updated_utc=ci_item.updated_utc,
                        deleted_utc=ci_item.deleted_utc,
                    )
                )
                accepted["meal_combo_items"] += 1
            elif ci_item.updated_utc >= existing_ci.updated_utc:
                existing_ci.combo_id = cid
                existing_ci.food_item_id = fid
                existing_ci.quantity_mult = ci_item.quantity_mult
                existing_ci.sort_order = ci_item.sort_order
                existing_ci.updated_utc = ci_item.updated_utc
                existing_ci.deleted_utc = ci_item.deleted_utc
                accepted["meal_combo_items"] += 1
            else:
                conflicts += 1

        # 4e. Diet: Nutrition Goals
        for g_item in payload.nutrition_goals:
            existing_g = sess.execute(
                select(NutritionGoal).where(
                    NutritionGoal.user_id == user_id,
                    NutritionGoal.client_uuid == g_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_g is None:
                sess.add(
                    NutritionGoal(
                        user_id=user_id,
                        client_uuid=g_item.client_uuid,
                        goal_type=g_item.goal_type,
                        target_rate_kg_per_week=g_item.target_rate_kg_per_week,
                        target_body_fat_pct=g_item.target_body_fat_pct,
                        target_kcal=g_item.target_kcal,
                        target_protein_g=g_item.target_protein_g,
                        target_carbs_g=g_item.target_carbs_g,
                        target_fat_g=g_item.target_fat_g,
                        workout_eatback_pct=g_item.workout_eatback_pct,
                        water_goal_ml=g_item.water_goal_ml,
                        is_active=1 if g_item.is_active else 0,
                        created_utc=g_item.created_utc,
                        updated_utc=g_item.updated_utc,
                        deleted_utc=g_item.deleted_utc,
                    )
                )
                accepted["nutrition_goals"] += 1
            elif g_item.updated_utc >= existing_g.updated_utc:
                existing_g.goal_type = g_item.goal_type
                existing_g.target_rate_kg_per_week = g_item.target_rate_kg_per_week
                existing_g.target_body_fat_pct = g_item.target_body_fat_pct
                existing_g.target_kcal = g_item.target_kcal
                existing_g.target_protein_g = g_item.target_protein_g
                existing_g.target_carbs_g = g_item.target_carbs_g
                existing_g.target_fat_g = g_item.target_fat_g
                existing_g.workout_eatback_pct = g_item.workout_eatback_pct
                existing_g.water_goal_ml = g_item.water_goal_ml
                existing_g.is_active = 1 if g_item.is_active else 0
                existing_g.updated_utc = g_item.updated_utc
                existing_g.deleted_utc = g_item.deleted_utc
                accepted["nutrition_goals"] += 1
            else:
                conflicts += 1

        # 4f. Diet: Meal Entries
        alcohol_dates: set[str] = set()
        for m_item in payload.meal_entries:
            fid = _resolve_food_id(m_item.food_client_uuid)
            existing_m = sess.execute(
                select(MealEntry).where(
                    MealEntry.user_id == user_id,
                    MealEntry.client_uuid == m_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_m is None:
                sess.add(
                    MealEntry(
                        user_id=user_id,
                        client_uuid=m_item.client_uuid,
                        local_date=m_item.local_date,
                        logged_ts_utc=m_item.logged_ts_utc,
                        meal_type=m_item.meal_type,
                        food_item_id=fid,
                        name=m_item.name.strip(),
                        quantity_mult=m_item.quantity_mult,
                        serving_label=m_item.serving_label.strip() or "1 serving",
                        kcal=float(m_item.kcal),
                        protein_g=m_item.protein_g,
                        carbs_g=m_item.carbs_g,
                        fat_g=m_item.fat_g,
                        fiber_g=m_item.fiber_g,
                        sugar_g=m_item.sugar_g,
                        sodium_mg=m_item.sodium_mg,
                        alcohol_kcal=m_item.alcohol_kcal,
                        source=m_item.source,
                        notes=m_item.notes.strip(),
                        created_utc=m_item.created_utc,
                        updated_utc=m_item.updated_utc,
                        deleted_utc=m_item.deleted_utc,
                    )
                )
                accepted["meal_entries"] += 1
                if m_item.deleted_utc is None and (m_item.alcohol_kcal or 0.0) > 0:
                    alcohol_dates.add(m_item.local_date)
            elif m_item.updated_utc >= existing_m.updated_utc:
                existing_m.local_date = m_item.local_date
                existing_m.logged_ts_utc = m_item.logged_ts_utc
                existing_m.meal_type = m_item.meal_type
                existing_m.food_item_id = fid
                existing_m.name = m_item.name.strip()
                existing_m.quantity_mult = m_item.quantity_mult
                existing_m.serving_label = m_item.serving_label.strip() or "1 serving"
                existing_m.kcal = float(m_item.kcal)
                existing_m.protein_g = m_item.protein_g
                existing_m.carbs_g = m_item.carbs_g
                existing_m.fat_g = m_item.fat_g
                existing_m.fiber_g = m_item.fiber_g
                existing_m.sugar_g = m_item.sugar_g
                existing_m.sodium_mg = m_item.sodium_mg
                existing_m.alcohol_kcal = m_item.alcohol_kcal
                existing_m.source = m_item.source
                existing_m.notes = m_item.notes.strip()
                existing_m.updated_utc = m_item.updated_utc
                existing_m.deleted_utc = m_item.deleted_utc
                accepted["meal_entries"] += 1
                if m_item.deleted_utc is None and (m_item.alcohol_kcal or 0.0) > 0:
                    alcohol_dates.add(m_item.local_date)
            else:
                conflicts += 1

        for alc_date in alcohol_dates:
            ensure_alcohol_daily_note_tag(
                sess, user_id=user_id, local_date=alc_date, now_utc=server_utc
            )

        # 4g. Diet: Water Logs
        for water_item in payload.water_logs:
            existing_water = sess.execute(
                select(WaterLog).where(
                    WaterLog.user_id == user_id,
                    WaterLog.client_uuid == water_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_water is None:
                sess.add(
                    WaterLog(
                        user_id=user_id,
                        client_uuid=water_item.client_uuid,
                        local_date=water_item.local_date,
                        logged_ts_utc=water_item.logged_ts_utc,
                        amount_ml=water_item.amount_ml,
                        created_utc=water_item.created_utc,
                        updated_utc=water_item.updated_utc,
                        deleted_utc=water_item.deleted_utc,
                    )
                )
                accepted["water_logs"] += 1
            elif water_item.updated_utc >= existing_water.updated_utc:
                existing_water.local_date = water_item.local_date
                existing_water.logged_ts_utc = water_item.logged_ts_utc
                existing_water.amount_ml = water_item.amount_ml
                existing_water.updated_utc = water_item.updated_utc
                existing_water.deleted_utc = water_item.deleted_utc
                accepted["water_logs"] += 1
            else:
                conflicts += 1

        # 4h. Diet: Pending Meal Photos
        for p_item in payload.pending_meal_photos:
            existing_p = sess.execute(
                select(PendingMealPhoto).where(
                    PendingMealPhoto.user_id == user_id,
                    PendingMealPhoto.client_uuid == p_item.client_uuid,
                )
            ).scalar_one_or_none()
            if existing_p is None:
                sess.add(
                    PendingMealPhoto(
                        user_id=user_id,
                        client_uuid=p_item.client_uuid,
                        meal_group_uuid=p_item.meal_group_uuid,
                        local_date=p_item.local_date,
                        captured_ts_utc=p_item.captured_ts_utc,
                        meal_type=p_item.meal_type,
                        notes=p_item.notes.strip(),
                        location_label=p_item.location_label,
                        latitude=p_item.latitude,
                        longitude=p_item.longitude,
                        status=p_item.status,
                        meal_entry_client_uuid=p_item.meal_entry_client_uuid,
                        has_image=False if p_item.deleted_utc is not None else p_item.has_image,
                        created_utc=p_item.created_utc,
                        updated_utc=p_item.updated_utc,
                        deleted_utc=p_item.deleted_utc,
                    )
                )
                accepted["pending_meal_photos"] += 1
            elif p_item.updated_utc >= existing_p.updated_utc:
                existing_p.meal_group_uuid = p_item.meal_group_uuid
                existing_p.local_date = p_item.local_date
                existing_p.captured_ts_utc = p_item.captured_ts_utc
                existing_p.meal_type = p_item.meal_type
                existing_p.notes = p_item.notes.strip()
                existing_p.location_label = p_item.location_label
                existing_p.latitude = p_item.latitude
                existing_p.longitude = p_item.longitude
                existing_p.status = p_item.status
                existing_p.meal_entry_client_uuid = p_item.meal_entry_client_uuid
                existing_p.has_image = (
                    False
                    if p_item.deleted_utc is not None
                    else (existing_p.has_image or p_item.has_image)
                )
                existing_p.updated_utc = p_item.updated_utc
                existing_p.deleted_utc = p_item.deleted_utc
                accepted["pending_meal_photos"] += 1
            else:
                conflicts += 1

        # 4g. Workouts (8 tables in strict dependency order)
        conflicts += apply_workout_push(sess, user_id, payload, accepted)

        _touch_client(
            sess,
            client_id=payload.client_id,
            user_id=user_id,
            device_label=payload.device_label,
            app_version=payload.app_version,
            now_utc=server_utc,
            is_push=True,
        )

    # 5. Optional Watch Telemetry Push (idempotent natural-key upserts)
    affected_dates: set[str] = set()
    if payload.telemetry is not None:
        tel = payload.telemetry
        mac = normalize_mac(tel.source_device_mac)
        # Ensure device row exists so FK constraints pass cleanly
        with repo.session() as sess, sess.begin():
            if sess.get(Device, mac) is None:
                sess.add(
                    Device(
                        device_mac=mac,
                        name=None,
                        is_archived=0,
                        first_seen_utc=server_utc,
                        last_seen_utc=server_utc,
                    )
                )

        if tel.heart_rate_1m:
            st = repo.upsert_heart_rate_1m(
                tel.heart_rate_1m,
                fetched_raw=len(tel.heart_rate_1m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.heart_rate_1m)
        if tel.skin_temperature_1m:
            st = repo.upsert_skin_temperature_1m(
                tel.skin_temperature_1m,
                fetched_raw=len(tel.skin_temperature_1m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.skin_temperature_1m)
        if tel.sleep_respiratory_rate:
            st = repo.upsert_sleep_respiratory_rate(
                tel.sleep_respiratory_rate,
                fetched_raw=len(tel.sleep_respiratory_rate),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.sleep_respiratory_rate)
        if tel.daily_readiness_metrics:
            st = repo.upsert_daily_readiness_metrics(
                tel.daily_readiness_metrics,
                fetched_raw=len(tel.daily_readiness_metrics),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.daily_readiness_metrics)
        if tel.device_alarms:
            st = repo.upsert_device_alarms(
                tel.device_alarms,
                fetched_raw=len(tel.device_alarms),
                skipped_invalid=0,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
        if tel.heart_rate_5m:
            st = repo.upsert_heart_rate_5m(
                tel.heart_rate_5m,
                fetched_raw=len(tel.heart_rate_5m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.heart_rate_5m)
        if tel.activity_15m:
            st = repo.upsert_activity_15m(
                tel.activity_15m,
                fetched_raw=len(tel.activity_15m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.activity_15m)
        if tel.daily_activity_summary:
            for summary_dto in tel.daily_activity_summary:
                st = repo.upsert_daily_summary(summary_dto, user_id=user_id)
                accepted["telemetry_rows"] += st.inserted + st.updated
                affected_dates.add(summary_dto.local_date)
        if tel.spo2_hourly:
            st = repo.upsert_spo2_hourly(
                tel.spo2_hourly,
                fetched_raw=len(tel.spo2_hourly),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.spo2_hourly)
        if tel.stress_30m:
            st = repo.upsert_stress_30m(
                tel.stress_30m,
                fetched_raw=len(tel.stress_30m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.stress_30m)
        if tel.hrv_30m:
            st = repo.upsert_hrv_30m(
                tel.hrv_30m,
                fetched_raw=len(tel.hrv_30m),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.hrv_30m)
        if tel.sleep_sessions:
            st = repo.upsert_sleep_sessions(
                tel.sleep_sessions,
                fetched_raw=len(tel.sleep_sessions),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
            affected_dates.update(r.local_date for r in tel.sleep_sessions)
        if tel.point_measurements:
            st = repo.upsert_point_measurements(
                tel.point_measurements,
                fetched_raw=len(tel.point_measurements),
                skipped_invalid=0,
                user_id=user_id,
            )
            accepted["telemetry_rows"] += st.inserted + st.updated
        if tel.battery_readings:
            st = repo.upsert_battery_readings(tel.battery_readings)
            accepted["telemetry_rows"] += st.inserted + st.updated
        if tel.device_configs:
            with repo.session() as sess, sess.begin():
                for dc in tel.device_configs:
                    dc_mac = normalize_mac(dc.device_mac)
                    if dc_mac != mac:
                        continue
                    existing_dc = sess.get(DeviceConfig, (dc_mac, dc.config_key))
                    if existing_dc is None:
                        sess.add(
                            DeviceConfig(
                                device_mac=dc_mac,
                                config_key=dc.config_key,
                                config_json=dc.config_json,
                                raw_hex=dc.raw_hex,
                                updated_utc=dc.updated_utc,
                            )
                        )
                        accepted["telemetry_rows"] += 1
                    elif dc.updated_utc >= existing_dc.updated_utc:
                        existing_dc.config_json = dc.config_json
                        existing_dc.raw_hex = dc.raw_hex
                        existing_dc.updated_utc = dc.updated_utc
                        accepted["telemetry_rows"] += 1

    recomputed_dates: list[str] = []
    for d in sorted(affected_dates):
        compute_energy_score_for_date(repo, user_id=user_id, local_date=d, computed_utc=server_utc)
        recomputed_dates.append(d)

    with repo.session() as sess:
        sync_version = get_sync_version_token(sess, user_id=user_id)

    return MobileSyncPushResponse(
        server_utc=server_utc,
        sync_version=sync_version,
        accepted_counts=accepted,
        conflicts_resolved=conflicts,
        energy_dates_recomputed=recomputed_dates,
    )


def build_mobile_pull(
    session: Session,
    user_id: int,
    *,
    since_utc: int = 0,
    retention_days: int = 30,
    include_intraday: bool = True,
    cursor: str | None = None,
    page_days: int | None = None,
    now_utc: int | None = None,
    write_repo: WatchRepository | None = None,
    client_id: str | None = None,
    device_label: str | None = None,
    app_version: str | None = None,
) -> MobileSyncPullResponse:
    """Build a delta + rolling-retention pull snapshot for a mobile companion client."""
    server_utc = now_utc if now_utc is not None else int(time.time())
    user = session.get(User, user_id)
    if user is None:
        raise ValueError(f"User {user_id} not found")

    today = dt.datetime.now(dt.UTC).date()
    retention_start_dt = today - dt.timedelta(days=max(1, retention_days) - 1)
    start_date = retention_start_dt.isoformat()
    end_date = today.isoformat()

    is_continuation_page = cursor is not None
    if page_days is not None or cursor is not None:
        chunk_span = max(1, page_days or 30)
        chunk_end_dt = dt.date.fromisoformat(cursor) if cursor is not None else today
        if chunk_end_dt > today:
            chunk_end_dt = today
        chunk_start_dt = max(retention_start_dt, chunk_end_dt - dt.timedelta(days=chunk_span - 1))
        has_more = chunk_start_dt > retention_start_dt
        next_cursor = (chunk_start_dt - dt.timedelta(days=1)).isoformat() if has_more else None
    else:
        chunk_start_dt = retention_start_dt
        chunk_end_dt = today
        has_more = False
        next_cursor = None

    chunk_start_date = chunk_start_dt.isoformat()
    chunk_end_date = chunk_end_dt.isoformat()

    # Profile + assigned watches
    assign_rows = session.execute(
        select(DeviceAssignment, Device)
        .join(Device, Device.device_mac == DeviceAssignment.device_mac)
        .where(
            DeviceAssignment.user_id == user_id,
            DeviceAssignment.is_active == 1,
            Device.is_archived == 0,
        )
        .order_by(DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc())
    ).all()
    active_macs = [dev.device_mac for _, dev in assign_rows]
    last_sync_by_mac: dict[str, int | None] = {}
    if active_macs:
        sync_rows = session.execute(
            select(SyncRun.device_mac, func.max(SyncRun.finished_utc))
            .where(
                SyncRun.device_mac.in_(active_macs),
                SyncRun.status.in_(("completed", "partial")),
            )
            .group_by(SyncRun.device_mac)
        ).all()
        last_sync_by_mac = {mac: ts for mac, ts in sync_rows}

    assigned_watches = [
        MobileAssignedWatch(
            device_mac=dev.device_mac,
            name=dev.name,
            label=assign.label,
            firmware_rev=dev.firmware_rev,
            hardware_rev=dev.hardware_rev,
            driver_id=dev.driver_id,
            config_schema_json=dev.config_schema_json,
            sync_interval_minutes=dev.sync_interval_minutes,
            priority=assign.priority,
            last_sync_utc=last_sync_by_mac.get(dev.device_mac),
        )
        for assign, dev in assign_rows
    ]

    w_unit, h_unit, t_unit = resolve_profile_units(
        user.unit_system, user.weight_unit, user.height_unit, user.tape_unit
    )
    profile = MobileProfileSnapshot(
        user_id=user.user_id,
        slug=user.slug,
        display_name=user.display_name,
        timezone=user.timezone,
        unit_system=user.unit_system,
        weight_unit=w_unit,
        height_unit=h_unit,
        tape_unit=t_unit,
        birth_year=user.birth_year,
        birth_date=user.birth_date,
        sex=user.sex,
        height_cm=user.height_cm,
        avatar_updated_utc=user.avatar_updated_utc,
        assigned_watches=assigned_watches,
    )

    # Delta user-editable records & daily rollups are sent on page 1 (skipped on continuation pages)
    daily_notes: list[MobileDailyNoteItem] = []
    body_weight_logs: list[MobileBodyWeightItem] = []
    body_height_logs: list[MobileBodyHeightItem] = []
    body_measurement_sessions: list[MobileBodyMeasurementSessionItem] = []
    body_measurements: list[MobileBodyMeasurementItem] = []
    body_tape_custom_parts: list[MobileTapeCustomPartItem] = []
    body_tape_presets: list[MobileTapePresetItem] = []
    desired_configs: list[MobileDesiredConfigItem] = []
    actual_configs: list[MobileDeviceConfigItem] = []
    food_items_pull: list[MobileFoodItem] = []
    meal_combos_pull: list[MobileMealComboItem] = []
    meal_combo_items_pull: list[MobileMealComboEntryItem] = []
    nutrition_goals_pull: list[MobileNutritionGoalItem] = []
    meal_entries_pull: list[MobileMealEntryItem] = []
    water_logs_pull: list[MobileWaterLogItem] = []
    pending_meal_photos_pull: list[MobilePendingMealPhotoItem] = []
    workout_pull = WorkoutPullBundle([], [], [], [], [], [], [], [])
    daily_rollups: list[DailyMetricRow] = []

    if not is_continuation_page:
        notes_rows = session.scalars(
            select(DailyNote).where(
                DailyNote.user_id == user_id,
                DailyNote.updated_utc > since_utc,
            )
        ).all()
        daily_notes = [
            MobileDailyNoteItem(
                local_date=r.local_date,
                actual_sleep_start=r.actual_sleep_start,
                actual_sleep_end=r.actual_sleep_end,
                actual_sleep_quality=r.actual_sleep_quality,
                nap_windows_json=r.nap_windows_json,
                tags_json=r.tags_json,
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in notes_rows
        ]

        weight_rows = session.scalars(
            select(BodyWeightLog).where(
                BodyWeightLog.user_id == user_id,
                BodyWeightLog.updated_utc > since_utc,
                BodyWeightLog.client_uuid.is_not(None),
            )
        ).all()
        w_ids = [r.log_id for r in weight_rows]
        w_details: dict[int, BodyCompositionDetail] = {}
        if w_ids:
            w_details = {
                d.log_id: d
                for d in session.scalars(
                    select(BodyCompositionDetail).where(BodyCompositionDetail.log_id.in_(w_ids))
                ).all()
            }
        body_weight_logs = [
            MobileBodyWeightItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                measured_ts_utc=r.measured_ts_utc,
                weight_kg=r.weight_kg,
                bmi=r.bmi,
                body_fat_pct=r.body_fat_pct,
                source=r.source,  # type: ignore[arg-type]
                source_device_mac=r.source_device_mac,
                scale_slot_index=r.scale_slot_index,
                composition=(
                    serialize_composition_detail(w_details[r.log_id])
                    if r.log_id in w_details
                    else None
                ),
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in weight_rows
        ]

        height_rows = session.scalars(
            select(BodyHeightLog).where(
                BodyHeightLog.user_id == user_id,
                BodyHeightLog.updated_utc > since_utc,
                BodyHeightLog.client_uuid.is_not(None),
            )
        ).all()
        body_height_logs = [
            MobileBodyHeightItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                measured_ts_utc=r.measured_ts_utc,
                height_cm=r.height_cm,
                source=r.source,  # type: ignore[arg-type]
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in height_rows
        ]

        tape_sess_rows = session.scalars(
            select(BodyMeasurementSession).where(
                BodyMeasurementSession.user_id == user_id,
                BodyMeasurementSession.updated_utc > since_utc,
            )
        ).all()
        body_measurement_sessions = [
            MobileBodyMeasurementSessionItem(
                client_uuid=r.client_uuid,
                local_date=r.local_date,
                measured_ts_utc=r.measured_ts_utc,
                source=r.source,  # type: ignore[arg-type]
                source_device_mac=r.source_device_mac,
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in tape_sess_rows
        ]

        tape_meas_rows = session.scalars(
            select(BodyMeasurement).where(
                BodyMeasurement.user_id == user_id,
                BodyMeasurement.updated_utc > since_utc,
            )
        ).all()
        body_measurements = [
            MobileBodyMeasurementItem(
                client_uuid=r.client_uuid,
                session_client_uuid=r.session_client_uuid,
                part_key=r.part_key,
                value_cm=r.value_cm,
                source=r.source,  # type: ignore[arg-type]
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in tape_meas_rows
        ]

        tape_cp_rows = session.scalars(
            select(BodyTapeCustomPart).where(
                BodyTapeCustomPart.user_id == user_id,
                BodyTapeCustomPart.updated_utc > since_utc,
            )
        ).all()
        body_tape_custom_parts = [
            MobileTapeCustomPartItem(
                client_uuid=r.client_uuid,
                slot_key=r.slot_key,  # type: ignore[arg-type]
                label=r.label,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in tape_cp_rows
        ]

        tape_preset_rows = session.scalars(
            select(BodyTapePreset).where(
                BodyTapePreset.user_id == user_id,
                BodyTapePreset.updated_utc > since_utc,
            )
        ).all()
        body_tape_presets = [
            MobileTapePresetItem(
                client_uuid=r.client_uuid,
                name=r.name,
                part_keys=json.loads(r.part_keys_json) if r.part_keys_json else [],
                sort_order=r.sort_order,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in tape_preset_rows
        ]

        if active_macs:
            desired_rows = session.scalars(
                select(DesiredDeviceConfig).where(
                    DesiredDeviceConfig.device_mac.in_(active_macs),
                    DesiredDeviceConfig.updated_utc > since_utc,
                )
            ).all()
            desired_configs = [
                MobileDesiredConfigItem(
                    device_mac=r.device_mac,
                    config_key=r.config_key,
                    config_json=r.config_json,
                    updated_utc=r.updated_utc,
                    applied_utc=r.applied_utc,
                    deleted_utc=r.deleted_utc,
                )
                for r in desired_rows
            ]
            cfg_rows = session.scalars(
                select(DeviceConfig).where(
                    DeviceConfig.device_mac.in_(active_macs),
                    DeviceConfig.updated_utc > since_utc,
                )
            ).all()
            actual_configs = [
                MobileDeviceConfigItem(
                    device_mac=r.device_mac,
                    config_key=r.config_key,
                    config_json=r.config_json,
                    raw_hex=r.raw_hex,
                    updated_utc=r.updated_utc,
                )
                for r in cfg_rows
            ]

        # Daily rollups across the configured retention window
        daily_rollups = query_daily_rollups(
            session, user_id=user_id, start_date=start_date, end_date=end_date
        )

        # Diet records (LWW + tombstones)
        food_rows = session.scalars(
            select(FoodItem).where(
                FoodItem.user_id == user_id,
                FoodItem.updated_utc > since_utc,
                FoodItem.client_uuid.is_not(None),
            )
        ).all()
        food_items_pull = [
            MobileFoodItem(
                client_uuid=r.client_uuid or "",
                name=r.name,
                brand=r.brand,
                barcode=r.barcode,
                serving_size_label=r.serving_size_label,
                serving_grams=r.serving_grams,
                kcal=r.kcal,
                protein_g=r.protein_g,
                carbs_g=r.carbs_g,
                fat_g=r.fat_g,
                fiber_g=r.fiber_g,
                sugar_g=r.sugar_g,
                sodium_mg=r.sodium_mg,
                alcohol_kcal=r.alcohol_kcal,
                is_favorite=bool(r.is_favorite),
                source=r.source,  # type: ignore[arg-type]
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in food_rows
        ]

        # Build id -> client_uuid lookup maps for relational links
        food_id_to_uuid = {
            int(fid): str(cu)
            for fid, cu in session.execute(
                select(FoodItem.food_id, FoodItem.client_uuid).where(
                    FoodItem.user_id == user_id,
                    FoodItem.client_uuid.is_not(None),
                )
            ).all()
        }
        combo_id_to_uuid = {
            int(cid): str(cu)
            for cid, cu in session.execute(
                select(MealCombo.combo_id, MealCombo.client_uuid).where(
                    MealCombo.user_id == user_id,
                    MealCombo.client_uuid.is_not(None),
                )
            ).all()
        }

        combo_rows = session.scalars(
            select(MealCombo).where(
                MealCombo.user_id == user_id,
                MealCombo.updated_utc > since_utc,
                MealCombo.client_uuid.is_not(None),
            )
        ).all()
        meal_combos_pull = [
            MobileMealComboItem(
                client_uuid=r.client_uuid or "",
                name=r.name,
                default_meal_type=r.default_meal_type,  # type: ignore[arg-type]
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in combo_rows
        ]

        combo_item_rows = session.scalars(
            select(MealComboItem).where(
                MealComboItem.user_id == user_id,
                MealComboItem.updated_utc > since_utc,
                MealComboItem.client_uuid.is_not(None),
            )
        ).all()
        meal_combo_items_pull = [
            MobileMealComboEntryItem(
                client_uuid=r.client_uuid or "",
                combo_client_uuid=combo_id_to_uuid[r.combo_id],
                food_client_uuid=food_id_to_uuid[r.food_item_id],
                quantity_mult=r.quantity_mult,
                sort_order=r.sort_order,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in combo_item_rows
            if r.combo_id in combo_id_to_uuid and r.food_item_id in food_id_to_uuid
        ]

        goal_rows = session.scalars(
            select(NutritionGoal).where(
                NutritionGoal.user_id == user_id,
                NutritionGoal.updated_utc > since_utc,
                NutritionGoal.client_uuid.is_not(None),
            )
        ).all()
        nutrition_goals_pull = [
            MobileNutritionGoalItem(
                client_uuid=r.client_uuid or "",
                goal_type=r.goal_type,  # type: ignore[arg-type]
                target_rate_kg_per_week=r.target_rate_kg_per_week,
                target_body_fat_pct=r.target_body_fat_pct,
                target_kcal=r.target_kcal,
                target_protein_g=r.target_protein_g,
                target_carbs_g=r.target_carbs_g,
                target_fat_g=r.target_fat_g,
                workout_eatback_pct=r.workout_eatback_pct,
                water_goal_ml=r.water_goal_ml,
                is_active=bool(r.is_active),
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in goal_rows
        ]

        meal_rows = session.scalars(
            select(MealEntry).where(
                MealEntry.user_id == user_id,
                MealEntry.updated_utc > since_utc,
                MealEntry.client_uuid.is_not(None),
                MealEntry.local_date >= start_date,
                MealEntry.local_date <= end_date,
            )
        ).all()
        meal_entries_pull = [
            MobileMealEntryItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                logged_ts_utc=r.logged_ts_utc,
                meal_type=r.meal_type,  # type: ignore[arg-type]
                food_client_uuid=(
                    food_id_to_uuid.get(r.food_item_id) if r.food_item_id is not None else None
                ),
                name=r.name,
                quantity_mult=r.quantity_mult,
                serving_label=r.serving_label,
                kcal=r.kcal,
                protein_g=r.protein_g,
                carbs_g=r.carbs_g,
                fat_g=r.fat_g,
                fiber_g=r.fiber_g,
                sugar_g=r.sugar_g,
                sodium_mg=r.sodium_mg,
                alcohol_kcal=r.alcohol_kcal,
                source=r.source,  # type: ignore[arg-type]
                notes=r.notes,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in meal_rows
        ]

        water_rows = session.scalars(
            select(WaterLog).where(
                WaterLog.user_id == user_id,
                WaterLog.updated_utc > since_utc,
                WaterLog.client_uuid.is_not(None),
                WaterLog.local_date >= start_date,
                WaterLog.local_date <= end_date,
            )
        ).all()
        water_logs_pull = [
            MobileWaterLogItem(
                client_uuid=r.client_uuid or "",
                local_date=r.local_date,
                logged_ts_utc=r.logged_ts_utc,
                amount_ml=r.amount_ml,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in water_rows
        ]

        pending_photo_rows = session.scalars(
            select(PendingMealPhoto)
            .where(
                PendingMealPhoto.user_id == user_id,
                PendingMealPhoto.updated_utc > since_utc,
                PendingMealPhoto.local_date >= start_date,
                PendingMealPhoto.local_date <= end_date,
            )
            .order_by(PendingMealPhoto.captured_ts_utc.asc(), PendingMealPhoto.photo_id.asc())
        ).all()
        pending_meal_photos_pull = [
            MobilePendingMealPhotoItem(
                client_uuid=r.client_uuid,
                meal_group_uuid=r.meal_group_uuid,
                local_date=r.local_date,
                captured_ts_utc=r.captured_ts_utc,
                meal_type=r.meal_type,  # type: ignore[arg-type]
                notes=r.notes,
                location_label=r.location_label,
                latitude=r.latitude,
                longitude=r.longitude,
                status=r.status,  # type: ignore[arg-type]
                meal_entry_client_uuid=r.meal_entry_client_uuid,
                has_image=r.has_image,
                created_utc=r.created_utc,
                updated_utc=r.updated_utc,
                deleted_utc=r.deleted_utc,
            )
            for r in pending_photo_rows
        ]

        workout_pull = collect_workout_pull(
            session=session,
            user_id=user_id,
            since_utc=since_utc,
            cutoff_date=start_date,
        )

    energy_rows = session.scalars(
        select(EnergyScore5m).where(
            EnergyScore5m.user_id == user_id,
            EnergyScore5m.local_date >= chunk_start_date,
            EnergyScore5m.local_date <= chunk_end_date,
            EnergyScore5m.computed_utc > since_utc,
        )
    ).all()
    energy_scores_5m = [
        MobileEnergyScoreItem(
            local_date=r.local_date,
            slot_index=r.slot_index,
            score=r.score,
            delta=r.delta,
            driver=r.driver,
            computed_utc=r.computed_utc,
        )
        for r in energy_rows
    ]

    hr_items: list[MobileHeartRateItem] = []
    act_items: list[MobileActivityItem] = []
    spo2_items: list[MobileSpO2Item] = []
    stress_items: list[MobileStressItem] = []
    hrv_items: list[MobileHRVItem] = []
    sleep_items: list[MobileSleepSessionItem] = []
    batt_items: list[MobileBatteryItem] = []

    if include_intraday:
        # For incremental pulls, re-fetch buckets from since_utc - 24h to cover late watch syncs
        intraday_min_ts = max(0, since_utc - 86400) if since_utc > 0 else 0

        hr_rows = session.scalars(
            select(HeartRate5m).where(
                HeartRate5m.user_id == user_id,
                HeartRate5m.local_date >= chunk_start_date,
                HeartRate5m.local_date <= chunk_end_date,
                HeartRate5m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        hr_items = [
            MobileHeartRateItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                bpm=r.bpm,
            )
            for r in hr_rows
        ]

        act_rows = session.scalars(
            select(Activity15m).where(
                Activity15m.user_id == user_id,
                Activity15m.local_date >= chunk_start_date,
                Activity15m.local_date <= chunk_end_date,
                Activity15m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        act_items = [
            MobileActivityItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                steps=r.steps,
                calories=r.calories,
                distance_m=r.distance_m,
            )
            for r in act_rows
        ]

        spo2_rows = session.scalars(
            select(SpO2Hourly).where(
                SpO2Hourly.user_id == user_id,
                SpO2Hourly.local_date >= chunk_start_date,
                SpO2Hourly.local_date <= chunk_end_date,
                SpO2Hourly.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        spo2_items = [
            MobileSpO2Item(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                hour_index=r.hour_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                min_spo2=r.min_spo2,
                max_spo2=r.max_spo2,
            )
            for r in spo2_rows
        ]

        stress_rows = session.scalars(
            select(Stress30m).where(
                Stress30m.user_id == user_id,
                Stress30m.local_date >= chunk_start_date,
                Stress30m.local_date <= chunk_end_date,
                Stress30m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        stress_items = [
            MobileStressItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                stress_value=r.stress_value,
            )
            for r in stress_rows
        ]

        hrv_rows = session.scalars(
            select(HRV30m).where(
                HRV30m.user_id == user_id,
                HRV30m.local_date >= chunk_start_date,
                HRV30m.local_date <= chunk_end_date,
                HRV30m.bucket_ts_utc >= intraday_min_ts,
            )
        ).all()
        hrv_items = [
            MobileHRVItem(
                source_device_mac=r.source_device_mac,
                local_date=r.local_date,
                slot_index=r.slot_index,
                bucket_ts_utc=r.bucket_ts_utc,
                tz_offset_min=r.tz_offset_min,
                hrv_ms=r.hrv_ms,
            )
            for r in hrv_rows
        ]

        sleep_rows = session.scalars(
            select(SleepSession).where(
                SleepSession.user_id == user_id,
                SleepSession.local_date >= chunk_start_date,
                SleepSession.local_date <= chunk_end_date,
                SleepSession.end_ts_utc >= intraday_min_ts,
            )
        ).all()
        if sleep_rows:
            s_ids = [s.session_id for s in sleep_rows]
            seg_rows = session.scalars(
                select(SleepSegment)
                .where(SleepSegment.session_id.in_(s_ids))
                .order_by(SleepSegment.session_id.asc(), SleepSegment.seq_index.asc())
            ).all()
            segs_by_id: dict[int, list[MobileSleepSegmentItem]] = {}
            for seg in seg_rows:
                segs_by_id.setdefault(seg.session_id, []).append(
                    MobileSleepSegmentItem(
                        seq_index=seg.seq_index,
                        stage=seg.stage,
                        raw_stage_code=seg.raw_stage_code,
                        start_ts_utc=seg.start_ts_utc,
                        duration_min=seg.duration_min,
                    )
                )
            sleep_items = [
                MobileSleepSessionItem(
                    source_device_mac=s.source_device_mac,
                    local_date=s.local_date,
                    is_nap=bool(s.is_nap),
                    start_ts_utc=s.start_ts_utc,
                    end_ts_utc=s.end_ts_utc,
                    tz_offset_min=s.tz_offset_min,
                    total_min=s.total_min,
                    deep_min=s.deep_min,
                    light_min=s.light_min,
                    rem_min=s.rem_min,
                    awake_min=s.awake_min,
                    segments=segs_by_id.get(s.session_id, []),
                )
                for s in sleep_rows
            ]

        if active_macs and not is_continuation_page:
            min_batt_ts = max(
                intraday_min_ts,
                int(
                    dt.datetime.combine(
                        today - dt.timedelta(days=max(1, retention_days)),
                        dt.time.min,
                        tzinfo=dt.UTC,
                    ).timestamp()
                ),
            )
            batt_rows = session.scalars(
                select(BatteryReading).where(
                    BatteryReading.device_mac.in_(active_macs),
                    BatteryReading.recorded_ts_utc >= min_batt_ts,
                )
            ).all()
            batt_items = [
                MobileBatteryItem(
                    device_mac=b.device_mac,
                    recorded_ts_utc=b.recorded_ts_utc,
                    level_pct=b.level_pct,
                    is_charging=bool(b.is_charging),
                    source=b.source,
                )
                for b in batt_rows
            ]

    if write_repo is not None and client_id:
        with write_repo.session() as w_sess, w_sess.begin():
            _touch_client(
                w_sess,
                client_id=client_id,
                user_id=user_id,
                device_label=device_label,
                app_version=app_version,
                now_utc=server_utc,
                is_push=False,
            )

    hr_1m_items = [
        HeartRate1mDTO(
            device_mac=r.source_device_mac,
            local_date=r.local_date,
            minute_index=r.minute_index,
            bucket_ts_utc=r.bucket_ts_utc,
            tz_offset_min=r.tz_offset_min,
            avg_bpm=r.avg_bpm,
            min_bpm=r.min_bpm,
            max_bpm=r.max_bpm,
            sample_count=r.sample_count,
        )
        for r in session.execute(
            select(HeartRate1m)
            .where(
                HeartRate1m.user_id == user_id,
                HeartRate1m.local_date >= chunk_start_date,
                HeartRate1m.local_date <= chunk_end_date,
            )
            .order_by(HeartRate1m.local_date.asc(), HeartRate1m.minute_index.asc())
        ).scalars()
    ]
    skin_temp_1m_items = [
        SkinTemperature1mDTO(
            device_mac=r.source_device_mac,
            local_date=r.local_date,
            minute_index=r.minute_index,
            bucket_ts_utc=r.bucket_ts_utc,
            tz_offset_min=r.tz_offset_min,
            temp_c=r.temp_c,
            flags=r.flags,
        )
        for r in session.execute(
            select(SkinTemperature1m)
            .where(
                SkinTemperature1m.user_id == user_id,
                SkinTemperature1m.local_date >= chunk_start_date,
                SkinTemperature1m.local_date <= chunk_end_date,
            )
            .order_by(SkinTemperature1m.local_date.asc(), SkinTemperature1m.minute_index.asc())
        ).scalars()
    ]
    resp_rate_items = [
        SleepRespiratoryRateDTO(
            device_mac=r.source_device_mac,
            local_date=r.local_date,
            measured_ts_utc=r.measured_ts_utc,
            tz_offset_min=r.tz_offset_min,
            breaths_per_min=r.breaths_per_min,
            is_event=bool(r.is_event),
            snr=r.snr,
        )
        for r in session.execute(
            select(SleepRespiratoryRate)
            .where(
                SleepRespiratoryRate.user_id == user_id,
                SleepRespiratoryRate.local_date >= chunk_start_date,
                SleepRespiratoryRate.local_date <= chunk_end_date,
            )
            .order_by(SleepRespiratoryRate.measured_ts_utc.asc())
        ).scalars()
    ]
    readiness_items = [
        DailyReadinessMetricDTO(
            device_mac=r.source_device_mac,
            local_date=r.local_date,
            resting_hr_bpm=r.resting_hr_bpm,
            max_exercise_hr_bpm=r.max_exercise_hr_bpm,
            pai_score=r.pai_score,
            biocharge_score=r.biocharge_score,
            overnight_hrv_rmssd=r.overnight_hrv_rmssd,
            overnight_hrv_sdnn=r.overnight_hrv_sdnn,
            osa_odi=r.osa_odi,
            osa_score=r.osa_score,
            afib_event_count=r.afib_event_count,
            avg_skin_temp_c=r.avg_skin_temp_c,
            skin_temp_delta_c=r.skin_temp_delta_c,
            updated_utc=r.updated_utc,
        )
        for r in session.execute(
            select(DailyReadinessMetric)
            .where(
                DailyReadinessMetric.user_id == user_id,
                DailyReadinessMetric.local_date >= chunk_start_date,
                DailyReadinessMetric.local_date <= chunk_end_date,
            )
            .order_by(DailyReadinessMetric.local_date.asc())
        ).scalars()
    ]
    alarm_items = (
        [
            DeviceAlarmDTO(
                device_mac=a.device_mac,
                alarm_slot=a.alarm_slot,
                hour=a.hour,
                minute=a.minute,
                repeat_mask=a.repeat_mask,
                enabled=bool(a.enabled),
                snooze=bool(a.snooze),
                title=a.title,
                desired_state_json=a.desired_state_json,
                applied_utc=a.applied_utc,
                updated_utc=a.updated_utc,
                deleted_utc=a.deleted_utc,
            )
            for a in session.execute(
                select(DeviceAlarm)
                .where(
                    DeviceAlarm.device_mac.in_(active_macs),
                    DeviceAlarm.updated_utc >= since_utc,
                )
                .order_by(DeviceAlarm.device_mac.asc(), DeviceAlarm.alarm_slot.asc())
            ).scalars()
        ]
        if active_macs
        else []
    )

    sync_version = get_sync_version_token(session, user_id=user_id)
    return MobileSyncPullResponse(
        server_utc=server_utc,
        sync_version=sync_version,
        retention_days=retention_days,
        since_utc=since_utc,
        has_more=has_more,
        next_cursor=next_cursor,
        profile=profile,
        daily_notes=daily_notes,
        body_weight_logs=body_weight_logs,
        body_height_logs=body_height_logs,
        body_measurement_sessions=body_measurement_sessions,
        body_measurements=body_measurements,
        body_tape_custom_parts=body_tape_custom_parts,
        body_tape_presets=body_tape_presets,
        desired_device_configs=desired_configs,
        device_configs=actual_configs,
        food_items=food_items_pull,
        meal_combos=meal_combos_pull,
        meal_combo_items=meal_combo_items_pull,
        nutrition_goals=nutrition_goals_pull,
        meal_entries=meal_entries_pull,
        water_logs=water_logs_pull,
        pending_meal_photos=pending_meal_photos_pull,
        workout_exercises=workout_pull.workout_exercises,
        workout_plans=workout_pull.workout_plans,
        workout_plan_items=workout_pull.workout_plan_items,
        workout_schedule=workout_pull.workout_schedule,
        workout_sessions=workout_pull.workout_sessions,
        workout_session_items=workout_pull.workout_session_items,
        workout_sets=workout_pull.workout_sets,
        workout_hr_samples=workout_pull.workout_hr_samples,
        daily_rollups=daily_rollups,
        energy_scores_5m=energy_scores_5m,
        heart_rate_5m=hr_items,
        activity_15m=act_items,
        spo2_hourly=spo2_items,
        stress_30m=stress_items,
        hrv_30m=hrv_items,
        sleep_sessions=sleep_items,
        battery_readings=batt_items,
        heart_rate_1m=hr_1m_items,
        skin_temperature_1m=skin_temp_1m_items,
        sleep_respiratory_rate=resp_rate_items,
        daily_readiness_metrics=readiness_items,
        device_alarms=alarm_items,
    )

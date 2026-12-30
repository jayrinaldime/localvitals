"""Pydantic v2 API response contracts for watch-viz."""

from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, Field, field_validator, model_validator

Polarity = Literal["positive", "negative", "neutral"]
TrendDirection = Literal["improving", "stable", "declining", "insufficient_data"]
RangePreset = Literal["7d", "30d", "90d", "1y"]
TrendRangePreset = Literal["7d", "30d", "90d", "1y"]
ConfigSyncState = Literal["synced", "pending", "drift", "unconfigured"]
MergeStrategy = Literal["max", "priority", "average"]
UnitSystem = Literal["metric", "imperial"]
WeightUnit = Literal["kg", "lb"]
HeightUnit = Literal["cm", "ft_in"]
TapeUnit = Literal["cm", "in"]
OmronRating = Literal["low", "normal", "high", "very_high"]


def resolve_profile_units(
    unit_system: str | None,
    weight_unit: str | None = None,
    height_unit: str | None = None,
    tape_unit: str | None = None,
) -> tuple[WeightUnit, HeightUnit, TapeUnit]:
    """Resolve independent (weight, height, tape) units with unit_system fallback."""
    is_imp = unit_system == "imperial"
    w: WeightUnit = (
        weight_unit  # type: ignore[assignment]
        if weight_unit in ("kg", "lb")
        else ("lb" if is_imp else "kg")
    )
    h: HeightUnit = (
        height_unit  # type: ignore[assignment]
        if height_unit in ("cm", "ft_in")
        else ("ft_in" if is_imp else "cm")
    )
    t: TapeUnit = (
        tape_unit  # type: ignore[assignment]
        if tape_unit in ("cm", "in")
        else ("in" if is_imp else "cm")
    )
    return w, h, t


class UserProfileSummary(BaseModel):
    user_id: int
    slug: str
    display_name: str
    timezone: str = "UTC"
    unit_system: UnitSystem = "metric"
    weight_unit: WeightUnit = "kg"
    height_unit: HeightUnit = "cm"
    tape_unit: TapeUnit = "cm"
    merge_strategy: MergeStrategy = "max"
    birth_year: int | None = None
    birth_date: str | None = None
    sex: str | None = None
    height_cm: float | None = None
    avatar_url: str | None = None
    avatar_updated_utc: int | None = None
    is_default: bool = False
    device_count: int = 0
    primary_watch_name: str | None = None
    last_sync_utc: int | None = None
    created_utc: int
    updated_utc: int


class UserCreateRequest(BaseModel):
    display_name: str = Field(min_length=1, max_length=128)
    slug: str | None = Field(default=None, max_length=64)
    timezone: str = Field(default="UTC", max_length=64)
    unit_system: UnitSystem = "metric"
    weight_unit: WeightUnit | None = None
    height_unit: HeightUnit | None = None
    tape_unit: TapeUnit | None = None
    merge_strategy: MergeStrategy = "max"
    birth_year: int | None = Field(default=None, ge=1900, le=2100)
    birth_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    sex: Literal["male", "female", "other"] | None = None
    height_cm: float | None = Field(default=None, ge=50.0, le=280.0)
    is_default: bool = False


class UserUpdateRequest(BaseModel):
    display_name: str | None = Field(default=None, min_length=1, max_length=128)
    slug: str | None = Field(default=None, max_length=64)
    timezone: str | None = Field(default=None, max_length=64)
    unit_system: UnitSystem | None = None
    weight_unit: WeightUnit | None = None
    height_unit: HeightUnit | None = None
    tape_unit: TapeUnit | None = None
    merge_strategy: MergeStrategy | None = None
    birth_year: int | None = Field(default=None, ge=1900, le=2100)
    birth_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    sex: Literal["male", "female", "other"] | None = None
    height_cm: float | None = Field(default=None, ge=50.0, le=280.0)
    is_default: bool | None = None


class UserDeleteResponse(BaseModel):
    user_id: int
    deleted: bool
    next_default_user_id: int | None = None


class DeviceSummary(BaseModel):
    device_mac: str
    name: str | None = None
    driver_id: str | None = None
    sync_interval_minutes: int | None = None
    firmware_rev: str | None = None
    hardware_rev: str | None = None
    last_seen_utc: int | None = None


class BatterySnapshot(BaseModel):
    level_pct: int
    is_charging: bool
    recorded_ts_utc: int
    source: str


class AssignedDeviceSummary(BaseModel):
    assignment_id: int
    device_mac: str
    user_id: int
    name: str | None = None
    label: str | None = None
    driver_id: str | None = None
    sync_interval_minutes: int | None = None
    config_schema: dict[str, Any] | None = None
    supports_alarms: bool = False
    has_auth_key: bool = False
    priority: int = 100
    preferred_roles: list[str] = Field(default_factory=list)
    is_active: bool = True
    assigned_at_utc: int
    firmware_rev: str | None = None
    hardware_rev: str | None = None
    last_seen_utc: int | None = None
    latest_battery: BatterySnapshot | None = None
    last_sync_utc: int | None = None
    last_sync_status: str | None = None


class BleScanDevice(BaseModel):
    device_mac: str
    os_address: str | None = None
    name: str | None = None
    rssi: int | None = None
    is_likely_watch: bool = False
    driver_id: str = "qcwireless_hk13"
    assigned_to_user_id: int | None = None
    assigned_to_display_name: str | None = None


class BleScanResponse(BaseModel):
    devices: list[BleScanDevice] = Field(default_factory=list)


class BleProbeRequest(BaseModel):
    device_mac: str = Field(min_length=11, max_length=32)
    device_name: str | None = None
    os_address: str | None = None
    driver_id: str | None = None


class BleProbeResponse(BaseModel):
    device_mac: str
    reachable: bool
    has_prior_data: bool = False
    days_detected: int = 0
    earliest_date: str | None = None
    error: str | None = None


class AssignDeviceRequest(BaseModel):
    device_mac: str = Field(min_length=11, max_length=32)
    device_name: str | None = None
    os_address: str | None = None
    label: str | None = Field(default=None, max_length=64)
    driver_id: str | None = None
    sync_interval_minutes: int | None = Field(default=None, ge=5, le=1440)
    auth_key: str | None = None
    verify_ble: bool = False
    priority: int = Field(default=100, ge=1, le=999)
    preferred_roles: list[str] = Field(default_factory=list)
    reset_before_assign: bool = False


class DeviceAuthKeyResponse(BaseModel):
    device_mac: str
    has_auth_key: bool
    auth_key: str | None = None


class DeviceAuthKeyUpdateRequest(BaseModel):
    auth_key: str = Field(min_length=1, max_length=128)
    verify_ble: bool = False


class DeviceAuthKeyUpdateResponse(BaseModel):
    device_mac: str
    has_auth_key: bool
    verified: bool = False


class DeviceAuthKeyDeleteResponse(BaseModel):
    device_mac: str
    has_auth_key: bool
    deleted: bool


class UpdateAssignmentRequest(BaseModel):
    label: str | None = Field(default=None, max_length=64)
    priority: int | None = Field(default=None, ge=1, le=999)
    preferred_roles: list[str] | None = None


class UnassignDeviceRequest(BaseModel):
    force_without_reset: bool = False
    archive_device: bool = False


class UnassignDeviceResponse(BaseModel):
    device_mac: str
    unassigned: bool
    ble_reset_attempted: bool = False
    ble_reset_succeeded: bool = False
    requires_force_confirm: bool = False
    message: str = ""


class MetaResponse(BaseModel):
    users_count: int = 0
    active_user: UserProfileSummary | None = None
    device: DeviceSummary | None = None
    devices: list[AssignedDeviceSummary] = Field(default_factory=list)
    earliest_date: str | None = None
    latest_date: str | None = None
    total_days: int = 0
    complete_days: int = 0
    sync_version: str
    last_sync_utc: int | None = None
    last_sync_status: str | None = None
    latest_battery: BatterySnapshot | None = None


class VersionResponse(BaseModel):
    sync_version: str
    server_utc: int


class BaselineBand(BaseModel):
    mean: float
    std: float
    low: float
    high: float
    sample_days: int


class KpiDelta(BaseModel):
    delta_abs: float | None = None
    delta_pct: float | None = None
    polarity: Polarity = "neutral"
    label: str = ""


class KpiCardData(BaseModel):
    key: str
    title: str
    value: float | None = None
    formatted_value: str
    unit: str = ""
    subtitle: str = ""
    delta: KpiDelta | None = None
    status_badge: str | None = None
    sparkline: list[float | None] = []


class HrPoint(BaseModel):
    slot_index: int
    time_label: str
    ts_utc: int
    bpm: int


class EnergyPoint(BaseModel):
    slot_index: int
    time_label: str
    score: int
    delta: float
    driver: str


class ActivityPoint(BaseModel):
    slot_index: int
    time_label: str
    ts_utc: int
    steps: int
    calories: int
    distance_m: int


class StressPoint(BaseModel):
    slot_index: int
    time_label: str
    ts_utc: int
    stress_value: int
    zone: str


class HrvPoint(BaseModel):
    slot_index: int
    time_label: str
    ts_utc: int
    hrv_ms: int


class SpO2Point(BaseModel):
    hour_index: int
    time_label: str
    ts_utc: int
    min_spo2: int
    max_spo2: int


class SleepSegmentData(BaseModel):
    seq_index: int
    stage: str
    start_ts_utc: int
    duration_min: int


class SleepSessionData(BaseModel):
    session_id: int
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
    efficiency_pct: float | None = None
    segments: list[SleepSegmentData] = []


class PointMeasurementData(BaseModel):
    metric_type: str
    measured_ts_utc: int
    tz_offset_min: int
    value: float
    source: str


class AlertData(BaseModel):
    alert_type: str
    triggered_ts_utc: int
    value: float | None = None
    message: str


class HrZoneBreakdown(BaseModel):
    rest_pct: float = 0.0
    light_pct: float = 0.0
    moderate_pct: float = 0.0
    vigorous_pct: float = 0.0
    peak_pct: float = 0.0


class StressZoneBreakdown(BaseModel):
    relaxed_pct: float = 0.0
    normal_pct: float = 0.0
    medium_pct: float = 0.0
    high_pct: float = 0.0


class WorkoutOverlayHrSample(BaseModel):
    ts_utc: int
    bpm: int
    hr_zone: int | None = None


class WorkoutOverlaySession(BaseModel):
    session_id: int
    title: str
    workout_type: str
    workout_subtype: str
    start_ts_utc: int
    end_ts_utc: int | None = None
    tz_offset_min: int = 0
    active_duration_sec: int = 0
    calories_burned: float | None = None
    calories_source: str = "estimated"
    avg_hr_bpm: int | None = None
    max_hr_bpm: int | None = None
    hr_samples: list[WorkoutOverlayHrSample] = Field(default_factory=list)


class Hr1mPoint(BaseModel):
    minute_index: int
    time_label: str
    ts_utc: int
    avg_bpm: int
    min_bpm: int
    max_bpm: int
    sample_count: int = 1


class SkinTempPoint(BaseModel):
    minute_index: int
    time_label: str
    ts_utc: int
    temp_c: float
    flags: int = 0


class RespiratoryRatePoint(BaseModel):
    measured_ts_utc: int
    time_label: str
    breaths_per_min: float
    is_event: bool = False
    snr: float | None = None


class DailyReadinessDto(BaseModel):
    resting_hr_bpm: int | None = None
    max_exercise_hr_bpm: int | None = None
    pai_score: float | None = None
    biocharge_score: int | None = None
    overnight_hrv_rmssd: float | None = None
    overnight_hrv_sdnn: float | None = None
    osa_odi: float | None = None
    osa_score: int | None = None
    afib_event_count: int = 0
    avg_skin_temp_c: float | None = None
    skin_temp_delta_c: float | None = None


class Hr1sSample(BaseModel):
    ts_utc: int
    bpm: int


class Hr1sWindowResponse(BaseModel):
    start_ts: int
    end_ts: int
    sample_count: int
    samples: list[Hr1sSample] = Field(default_factory=list)


class TodayDashboardResponse(BaseModel):
    date: str
    user_id: int | None = None
    device_mac: str | None = None
    wear_coverage_pct: float
    hr_slots_count: int
    expected_hr_slots: int
    is_complete: bool
    resting_hr_bpm: float | None = None
    overnight_hrv_ms: float | None = None
    hr_resolution: Literal["1m", "5m"] = "5m"
    stress_resolution: Literal["1m", "30m"] = "30m"
    activity_resolution: Literal["1m", "15m"] = "15m"
    spo2_resolution: Literal["5m", "hourly"] = "hourly"
    kpis: list[KpiCardData]
    heart_rate: list[HrPoint]
    heart_rate_1m: list[Hr1mPoint] = Field(default_factory=list)
    energy: list[EnergyPoint]
    activity: list[ActivityPoint]
    stress: list[StressPoint]
    hrv: list[HrvPoint]
    spo2: list[SpO2Point]
    skin_temperature: list[SkinTempPoint] = Field(default_factory=list)
    respiratory_rate: list[RespiratoryRatePoint] = Field(default_factory=list)
    daily_readiness: DailyReadinessDto | None = None
    sleep_sessions: list[SleepSessionData]
    point_measurements: list[PointMeasurementData]
    alerts: list[AlertData]
    hr_zones: HrZoneBreakdown
    stress_zones: StressZoneBreakdown
    workouts: list[WorkoutOverlaySession] = Field(default_factory=list)


class DailyMetricRow(BaseModel):
    date: str
    wear_coverage_pct: float
    is_complete: bool
    steps: int | None = None
    running_steps: int | None = None
    calories: int | None = None
    distance_m: int | None = None
    active_seconds: int | None = None
    hr_min: int | None = None
    hr_avg: float | None = None
    hr_max: int | None = None
    resting_hr: float | None = None
    hrv_avg: float | None = None
    overnight_hrv: float | None = None
    stress_avg: float | None = None
    stress_relaxed_pct: float = 0.0
    stress_normal_pct: float = 0.0
    stress_medium_pct: float = 0.0
    stress_high_pct: float = 0.0
    spo2_min: int | None = None
    spo2_max: int | None = None
    sleep_total_min: int | None = None
    sleep_deep_min: int | None = None
    sleep_light_min: int | None = None
    sleep_rem_min: int | None = None
    sleep_awake_min: int | None = None
    sleep_efficiency_pct: float | None = None
    sleep_source: Literal["watch", "note"] | None = None
    watch_sleep_total_min: int | None = None
    bedtime_hour: float | None = None
    waketime_hour: float | None = None
    energy_peak: int | None = None
    energy_min: int | None = None
    energy_end: int | None = None


class PeriodRollupRow(BaseModel):
    period_key: str
    label: str
    start_date: str
    end_date: str
    wear_days: int
    steps_avg: float | None = None
    steps_min: int | None = None
    steps_max: int | None = None
    sleep_avg_min: float | None = None
    resting_hr_avg: float | None = None
    resting_hr_min: float | None = None
    resting_hr_max: float | None = None
    overnight_hrv_avg: float | None = None
    overnight_hrv_min: float | None = None
    overnight_hrv_max: float | None = None
    stress_avg: float | None = None
    spo2_min: int | None = None
    energy_peak_avg: float | None = None


class TimeOfDayCell(BaseModel):
    weekday: int  # 0=Mon .. 6=Sun
    hour: int  # 0..23
    stress_avg: float | None = None
    hr_avg: float | None = None
    steps_avg: float | None = None


class RangeDashboardResponse(BaseModel):
    range: RangePreset
    anchor_date: str
    start_date: str
    end_date: str
    include_incomplete: bool
    complete_days: int
    total_days_with_data: int
    kpis: list[KpiCardData]
    daily: list[DailyMetricRow]
    sma7: dict[str, list[float | None]]
    baselines: dict[str, BaselineBand | None]
    weekly_rollups: list[PeriodRollupRow] = []
    monthly_rollups: list[PeriodRollupRow] = []
    time_of_day_heatmap: list[TimeOfDayCell] = []


class TrendScorecardItem(BaseModel):
    metric: str
    title: str
    unit: str
    current_avg: float | None = None
    previous_avg: float | None = None
    delta_abs: float | None = None
    delta_pct: float | None = None
    polarity: Polarity = "neutral"
    direction: TrendDirection = "insufficient_data"
    slope_per_week: float | None = None
    sample_days: int = 0


class AnomalyItem(BaseModel):
    date: str
    category: str
    severity: Literal["info", "warning", "high"]
    title: str
    detail: str
    z_score: float | None = None


class WeekdayWeekendRow(BaseModel):
    metric: str
    label: str
    unit: str
    weekday_avg: float | None = None
    weekend_avg: float | None = None
    delta_abs: float | None = None
    weekday_days: int = 0
    weekend_days: int = 0


class TrendsResponse(BaseModel):
    range: TrendRangePreset
    anchor_date: str
    start_date: str
    end_date: str
    include_incomplete: bool
    complete_days: int
    scorecards: list[TrendScorecardItem]
    anomalies: list[AnomalyItem]
    weekday_vs_weekend: list[WeekdayWeekendRow]


class CorrelationPoint(BaseModel):
    date: str
    x: float
    y: float


class CorrelationResponse(BaseModel):
    range: Literal["30d", "90d", "1y"]
    x_metric: str
    y_metric: str
    lag: int
    sample_size: int
    pearson_r: float | None = None
    spearman_rho: float | None = None
    strength: str
    slope: float | None = None
    intercept: float | None = None
    points: list[CorrelationPoint]


class DeviceConfigItem(BaseModel):
    config_key: str
    config_json: str
    updated_utc: int


class SyncDomainLogItem(BaseModel):
    domain: str
    fetched_raw: int
    valid_records: int
    skipped_invalid: int
    inserted: int
    updated: int
    unchanged: int
    status: str
    error_message: str | None = None


class SyncRunItem(BaseModel):
    run_id: int
    started_utc: int
    finished_utc: int | None = None
    status: str
    lookback_days: int
    error_message: str | None = None
    domains: list[SyncDomainLogItem] = []


class DeviceStatusResponse(BaseModel):
    device: DeviceSummary | None = None
    configs: list[DeviceConfigItem] = []
    battery_history: list[BatterySnapshot] = []
    sync_runs: list[SyncRunItem] = []
    alerts: list[AlertData] = []


class SyncTriggerRequest(BaseModel):
    days: int | None = None
    device_mac: str | None = None
    user: str | None = None


class SyncJobStatus(BaseModel):
    job_id: int = 0
    state: Literal["idle", "running", "succeeded", "failed"] = "idle"
    already_running: bool = False
    started_utc: int | None = None
    finished_utc: int | None = None
    exit_code: int | None = None
    output_lines: list[str] = []
    error: str | None = None


class NapWindow(BaseModel):
    start: str = Field(pattern=r"^(?:[01]\d|2[0-3]):[0-5]\d$")
    end: str = Field(pattern=r"^(?:[01]\d|2[0-3]):[0-5]\d$")
    note: str | None = Field(default=None, max_length=200)


class DailyNoteUpsertRequest(BaseModel):
    actual_sleep_start: str | None = Field(default=None, pattern=r"^(?:[01]\d|2[0-3]):[0-5]\d$")
    actual_sleep_end: str | None = Field(default=None, pattern=r"^(?:[01]\d|2[0-3]):[0-5]\d$")
    actual_sleep_quality: int | None = Field(default=None, ge=1, le=5)
    nap_windows: list[NapWindow] = Field(default_factory=list, max_length=8)
    tags: list[str] = Field(default_factory=list, max_length=20)
    notes: str = Field(default="", max_length=10000)

    @field_validator("actual_sleep_start", "actual_sleep_end", mode="before")
    @classmethod
    def _empty_time_to_none(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @field_validator("notes", mode="before")
    @classmethod
    def _none_notes_to_empty(cls, value: object) -> object:
        if value is None:
            return ""
        return value


class DailyNoteResponse(BaseModel):
    local_date: str
    exists: bool = False
    actual_sleep_start: str | None = None
    actual_sleep_end: str | None = None
    actual_sleep_duration_min: int | None = None
    actual_sleep_quality: int | None = None
    nap_windows: list[NapWindow] = []
    tags: list[str] = []
    notes: str = ""
    watch_sleep_total_min: int | None = None
    watch_sleep_start: str | None = None
    watch_sleep_end: str | None = None
    created_utc: int | None = None
    updated_utc: int | None = None


class DailyNoteListResponse(BaseModel):
    items: list[DailyNoteResponse]
    total: int


class DailyNoteDeleteResponse(BaseModel):
    local_date: str
    deleted: bool


class HRConfigValues(BaseModel):
    enabled: bool
    interval_min: Literal[5, 10, 15, 20, 30, 60] = 10
    low_hr_threshold: int = Field(default=0, ge=0, le=220)
    high_hr_threshold: int = Field(default=0, ge=0, le=240)
    warning_switch: int = Field(default=0, ge=0, le=2)

    @model_validator(mode="after")
    def _validate_thresholds(self) -> HRConfigValues:
        if (
            self.low_hr_threshold > 0
            and self.high_hr_threshold > 0
            and self.low_hr_threshold >= self.high_hr_threshold
        ):
            raise ValueError("low_hr_threshold must be less than high_hr_threshold")
        return self


class SimpleSensorConfigValues(BaseModel):
    enabled: bool
    interval_min: int | None = Field(default=None, ge=1, le=120)


class HRConfigEntry(BaseModel):
    config_key: Literal["hr_continuous"] = "hr_continuous"
    status: ConfigSyncState = "unconfigured"
    desired: HRConfigValues | None = None
    actual: HRConfigValues | None = None
    desired_updated_utc: int | None = None
    actual_updated_utc: int | None = None
    applied_utc: int | None = None


class SimpleSensorConfigEntry(BaseModel):
    config_key: Literal["spo2_timed", "stress_continuous", "hrv_continuous"]
    status: ConfigSyncState = "unconfigured"
    desired: SimpleSensorConfigValues | None = None
    actual: SimpleSensorConfigValues | None = None
    desired_updated_utc: int | None = None
    actual_updated_utc: int | None = None
    applied_utc: int | None = None


class DynamicConfigFieldEntry(BaseModel):
    config_key: str
    status: ConfigSyncState = "unconfigured"
    desired: Any = None
    actual: Any = None
    desired_updated_utc: int | None = None
    actual_updated_utc: int | None = None
    applied_utc: int | None = None


class WatchConfigUpdateRequest(BaseModel):
    hr_continuous: HRConfigValues | None = None
    spo2_timed: SimpleSensorConfigValues | None = None
    stress_continuous: SimpleSensorConfigValues | None = None
    hrv_continuous: SimpleSensorConfigValues | None = None
    fields: dict[str, Any] | None = None


class WatchConfigResponse(BaseModel):
    device_mac: str | None = None
    device_name: str | None = None
    driver_id: str | None = None
    sync_interval_minutes: int | None = None
    config_schema: dict[str, Any] | None = None
    supports_alarms: bool = False
    overall_status: ConfigSyncState = "unconfigured"
    pending_count: int = 0
    drift_count: int = 0
    hr_continuous: HRConfigEntry = Field(default_factory=HRConfigEntry)
    spo2_timed: SimpleSensorConfigEntry = Field(
        default_factory=lambda: SimpleSensorConfigEntry(config_key="spo2_timed")
    )
    stress_continuous: SimpleSensorConfigEntry = Field(
        default_factory=lambda: SimpleSensorConfigEntry(config_key="stress_continuous")
    )
    hrv_continuous: SimpleSensorConfigEntry = Field(
        default_factory=lambda: SimpleSensorConfigEntry(config_key="hrv_continuous")
    )
    fields: dict[str, DynamicConfigFieldEntry] = Field(default_factory=dict)


class SyncIntervalUpdateRequest(BaseModel):
    sync_interval_minutes: int | None = Field(default=None, ge=5, le=1440)


class SyncIntervalUpdateResponse(BaseModel):
    device_mac: str
    sync_interval_minutes: int | None = None


class DeviceAlarmItem(BaseModel):
    device_mac: str
    alarm_slot: int = Field(ge=0, le=9)
    hour: int = Field(ge=0, le=23)
    minute: int = Field(ge=0, le=59)
    repeat_mask: int = Field(default=0, ge=0, le=127)
    enabled: bool = True
    snooze: bool = False
    title: str = Field(default="", max_length=64)
    status: ConfigSyncState = "unconfigured"
    applied_utc: int | None = None
    updated_utc: int


class DeviceAlarmUpsertRequest(BaseModel):
    alarm_slot: int | None = Field(default=None, ge=0, le=9)
    hour: int = Field(ge=0, le=23)
    minute: int = Field(ge=0, le=59)
    repeat_mask: int = Field(default=0, ge=0, le=127)
    enabled: bool = True
    snooze: bool = False
    title: str = Field(default="", max_length=64)


class DeviceAlarmDeleteResponse(BaseModel):
    device_mac: str
    alarm_slot: int
    deleted: bool


class WatchConfigDeleteResponse(BaseModel):
    device_mac: str | None = None
    cleared_count: int = 0


class DeviceActionResponse(BaseModel):
    action: str
    ok: bool
    message: str
    exit_code: int = 0
    output_lines: list[str] = Field(default_factory=list)


# ------------------------------------------------------------------
# Body Weight & Height Logs
# ------------------------------------------------------------------

BodyWeightSource = Literal["manual", "ble_scale", "import"]
BodyHeightSource = Literal["manual", "import"]
BmiCategory = Literal["underweight", "normal", "overweight", "obese"]
BodyRangePreset = Literal["1d", "30d", "90d", "1y", "all"]


class BodyCompositionDetailsDto(BaseModel):
    skeletal_muscle_pct: float | None = None
    visceral_fat_level: float | None = None
    bmr_kcal: int | None = None
    body_age_years: int | None = None
    subcutaneous_fat_pct: float | None = None
    skeletal_muscle_arms_pct: float | None = None
    skeletal_muscle_trunk_pct: float | None = None
    skeletal_muscle_legs_pct: float | None = None
    subcutaneous_fat_arms_pct: float | None = None
    subcutaneous_fat_trunk_pct: float | None = None
    subcutaneous_fat_legs_pct: float | None = None
    bmi_rating: OmronRating | None = None
    body_fat_rating: OmronRating | None = None
    visceral_fat_rating: OmronRating | None = None
    skeletal_muscle_rating: OmronRating | None = None
    skeletal_muscle_arms_rating: OmronRating | None = None
    skeletal_muscle_trunk_rating: OmronRating | None = None
    skeletal_muscle_legs_rating: OmronRating | None = None
    subcutaneous_fat_rating: OmronRating | None = None
    subcutaneous_fat_arms_rating: OmronRating | None = None
    subcutaneous_fat_trunk_rating: OmronRating | None = None
    subcutaneous_fat_legs_rating: OmronRating | None = None


class DerivedBodyMetricsDto(BaseModel):
    fat_mass_kg: float | None = None
    lean_mass_kg: float | None = None
    skeletal_muscle_mass_kg: float | None = None
    subcutaneous_fat_mass_kg: float | None = None
    internal_fat_mass_kg: float | None = None
    internal_fat_pct: float | None = None
    ffmi: float | None = None
    fmi: float | None = None
    muscle_to_fat_ratio: float | None = None


class BodyWeightStatsDto(BaseModel):
    min_kg: float | None = None
    max_kg: float | None = None
    mean_kg: float | None = None
    median_kg: float | None = None
    count: int = 0


class BodyPeriodDeltasDto(BaseModel):
    start_date: str | None = None
    end_date: str | None = None
    weight_delta_kg: float | None = None
    bmi_delta: float | None = None
    body_fat_pct_delta: float | None = None
    skeletal_muscle_pct_delta: float | None = None
    visceral_fat_delta: float | None = None
    bmr_kcal_delta: int | None = None
    fat_mass_kg_delta: float | None = None
    lean_mass_kg_delta: float | None = None
    skeletal_muscle_arms_pct_delta: float | None = None
    skeletal_muscle_trunk_pct_delta: float | None = None
    skeletal_muscle_legs_pct_delta: float | None = None
    subcutaneous_fat_arms_pct_delta: float | None = None
    subcutaneous_fat_trunk_pct_delta: float | None = None
    subcutaneous_fat_legs_pct_delta: float | None = None


class BodyWeightLogEntry(BaseModel):
    log_id: int
    user_id: int
    local_date: str
    measured_ts_utc: int
    weight_kg: float
    bmi: float | None = None
    body_fat_pct: float | None = None
    source: BodyWeightSource = "manual"
    source_device_mac: str | None = None
    scale_slot_index: int | None = None
    composition: BodyCompositionDetailsDto | None = None
    derived: DerivedBodyMetricsDto | None = None
    notes: str = ""
    created_utc: int
    updated_utc: int


class BodyWeightCreateRequest(BaseModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    weight_kg: float = Field(gt=0.0, le=500.0)
    measured_ts_utc: int | None = None
    bmi: float | None = Field(default=None, gt=0.0, le=100.0)
    body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    source: BodyWeightSource = "manual"
    notes: str = Field(default="", max_length=2000)


class BodyWeightUpdateRequest(BaseModel):
    local_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    weight_kg: float | None = Field(default=None, gt=0.0, le=500.0)
    measured_ts_utc: int | None = None
    bmi: float | None = Field(default=None, gt=0.0, le=100.0)
    body_fat_pct: float | None = Field(default=None, gt=0.0, lt=100.0)
    notes: str | None = Field(default=None, max_length=2000)


class BodyWeightListResponse(BaseModel):
    items: list[BodyWeightLogEntry] = Field(default_factory=list)
    total: int = 0


class BodyHeightLogEntry(BaseModel):
    log_id: int
    user_id: int
    local_date: str
    measured_ts_utc: int
    height_cm: float
    source: BodyHeightSource = "manual"
    notes: str = ""
    created_utc: int
    updated_utc: int


class BodyHeightCreateRequest(BaseModel):
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    height_cm: float = Field(gt=0.0, le=300.0)
    measured_ts_utc: int | None = None
    source: BodyHeightSource = "manual"
    notes: str = Field(default="", max_length=2000)


class BodyHeightUpdateRequest(BaseModel):
    local_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")
    height_cm: float | None = Field(default=None, gt=0.0, le=300.0)
    measured_ts_utc: int | None = None
    notes: str | None = Field(default=None, max_length=2000)


class BodyHeightListResponse(BaseModel):
    items: list[BodyHeightLogEntry] = Field(default_factory=list)
    total: int = 0


class BodyMetricDeleteResponse(BaseModel):
    log_id: int
    deleted: bool


class WeightTrendPoint(BaseModel):
    local_date: str
    weight_kg: float
    rolling_7d_avg_kg: float | None = None
    body_fat_pct: float | None = None


class HeightTrendPoint(BaseModel):
    local_date: str
    height_cm: float


class CompositionTrendPoint(BaseModel):
    local_date: str
    body_fat_pct: float | None = None
    skeletal_muscle_pct: float | None = None
    visceral_fat_level: float | None = None
    bmr_kcal: int | None = None
    lean_mass_kg: float | None = None
    fat_mass_kg: float | None = None
    skeletal_muscle_arms_pct: float | None = None
    skeletal_muscle_trunk_pct: float | None = None
    skeletal_muscle_legs_pct: float | None = None
    subcutaneous_fat_pct: float | None = None
    subcutaneous_fat_arms_pct: float | None = None
    subcutaneous_fat_trunk_pct: float | None = None
    subcutaneous_fat_legs_pct: float | None = None


class BodyMetricsSummaryResponse(BaseModel):
    user_id: int
    unit_system: UnitSystem = "metric"
    weight_unit: WeightUnit = "kg"
    height_unit: HeightUnit = "cm"
    tape_unit: TapeUnit = "cm"
    range_key: str = "30d"
    latest_weight: BodyWeightLogEntry | None = None
    latest_scale_entry: BodyWeightLogEntry | None = None
    latest_height: BodyHeightLogEntry | None = None
    profile_height_cm: float | None = None
    bmi: float | None = None
    bmi_category: BmiCategory | None = None
    composition: BodyCompositionDetailsDto | None = None
    derived: DerivedBodyMetricsDto | None = None
    weight_stats: BodyWeightStatsDto | None = None
    period_deltas: BodyPeriodDeltasDto | None = None
    weight_delta_30d_kg: float | None = None
    height_delta_total_cm: float | None = None
    weight_count: int = 0
    height_count: int = 0
    weight_trend: list[WeightTrendPoint] = Field(default_factory=list)
    height_trend: list[HeightTrendPoint] = Field(default_factory=list)
    composition_trend: list[CompositionTrendPoint] = Field(default_factory=list)
    weight_logs: list[BodyWeightLogEntry] = Field(default_factory=list)
    height_logs: list[BodyHeightLogEntry] = Field(default_factory=list)


# ---------------------------------------------------------------------------
# Body Tape Measurements (Renpho R-Y002 / Manual)
# ---------------------------------------------------------------------------

TAPE_STANDARD_PARTS: tuple[str, ...] = (
    "neck",
    "shoulder",
    "right_arm",
    "left_arm",
    "chest",
    "waist",
    "abdomen",
    "hip",
    "right_thigh",
    "left_thigh",
    "right_calf",
    "left_calf",
)
TAPE_CUSTOM_SLOTS: tuple[str, ...] = (
    "custom_1",
    "custom_2",
    "custom_3",
    "custom_4",
    "custom_5",
    "custom_6",
)
TAPE_ALL_PART_KEYS: tuple[str, ...] = TAPE_STANDARD_PARTS + TAPE_CUSTOM_SLOTS

TapePartKey = Literal[
    "neck",
    "shoulder",
    "right_arm",
    "left_arm",
    "chest",
    "waist",
    "abdomen",
    "hip",
    "right_thigh",
    "left_thigh",
    "right_calf",
    "left_calf",
    "custom_1",
    "custom_2",
    "custom_3",
    "custom_4",
    "custom_5",
    "custom_6",
]
TapeCustomSlotKey = Literal[
    "custom_1",
    "custom_2",
    "custom_3",
    "custom_4",
    "custom_5",
    "custom_6",
]
TapeSource = Literal["ble_tape_measure", "manual"]


class BodyMeasurementPartDto(BaseModel):
    measurement_id: int
    client_uuid: str
    part_key: str
    value_cm: float
    source: TapeSource = "manual"
    updated_utc: int


class BodyMeasurementSessionEntry(BaseModel):
    session_id: int
    client_uuid: str
    user_id: int
    local_date: str
    measured_ts_utc: int
    source: TapeSource = "manual"
    source_device_mac: str | None = None
    notes: str = ""
    parts: dict[str, float] = Field(default_factory=dict)
    items: list[BodyMeasurementPartDto] = Field(default_factory=list)
    created_utc: int
    updated_utc: int


class BodyMeasurementSessionCreateRequest(BaseModel):
    local_date: str = Field(..., min_length=10, max_length=10)
    measured_ts_utc: int | None = None
    source: TapeSource = "manual"
    source_device_mac: str | None = Field(default=None, max_length=32)
    notes: str = Field(default="", max_length=2000)
    parts: dict[TapePartKey, float] = Field(..., min_length=1)
    client_uuid: str | None = Field(default=None, min_length=36, max_length=36)


class BodyMeasurementSessionUpdateRequest(BaseModel):
    local_date: str | None = Field(default=None, min_length=10, max_length=10)
    measured_ts_utc: int | None = None
    notes: str | None = Field(default=None, max_length=2000)
    parts: dict[TapePartKey, float | None] | None = None


class BodyMeasurementSessionListResponse(BaseModel):
    items: list[BodyMeasurementSessionEntry] = Field(default_factory=list)
    total: int = 0


class BodyMeasurementSessionDeleteResponse(BaseModel):
    session_id: int
    deleted: bool


class TapeCustomPartEntry(BaseModel):
    custom_part_id: int
    client_uuid: str
    slot_key: TapeCustomSlotKey
    label: str
    updated_utc: int


class TapeCustomPartUpsertRequest(BaseModel):
    label: str = Field(..., min_length=1, max_length=64)


class TapePresetEntry(BaseModel):
    preset_id: int
    client_uuid: str
    name: str
    part_keys: list[str] = Field(default_factory=list)
    sort_order: int = 0
    updated_utc: int


class TapePresetUpsertRequest(BaseModel):
    name: str = Field(..., min_length=1, max_length=64)
    part_keys: list[TapePartKey] = Field(default_factory=list)
    sort_order: int = 0


class TapePartLatestDto(BaseModel):
    part_key: str
    label: str
    latest_cm: float
    latest_date: str
    previous_cm: float | None = None
    delta_cm: float | None = None
    delta_pct: float | None = None
    min_cm: float | None = None
    max_cm: float | None = None
    start_cm: float | None = None


class TapeLimbSymmetryDto(BaseModel):
    limb: str
    label: str
    left_part_key: str
    right_part_key: str
    left_cm: float | None = None
    right_cm: float | None = None
    diff_cm: float | None = None
    abs_diff_cm: float | None = None
    pct_diff: float | None = None


class TapeRatiosDto(BaseModel):
    whtr: float | None = None
    whtr_status: str | None = None
    whr: float | None = None
    chest_to_waist: float | None = None
    shoulder_to_waist: float | None = None
    navy_body_fat_pct: float | None = None


class TapeBiggestImpactItem(BaseModel):
    part_key: str
    label: str
    start_cm: float
    latest_cm: float
    delta_cm: float
    delta_pct: float


class TapeTrendPoint(BaseModel):
    local_date: str
    parts: dict[str, float] = Field(default_factory=dict)


class BodyMeasurementsSummaryResponse(BaseModel):
    user_id: int
    tape_unit: TapeUnit = "cm"
    range_key: str = "30d"
    session_count: int = 0
    latest_session: BodyMeasurementSessionEntry | None = None
    latest_parts: dict[str, TapePartLatestDto] = Field(default_factory=dict)
    ratios: TapeRatiosDto = Field(default_factory=TapeRatiosDto)
    limb_symmetry: list[TapeLimbSymmetryDto] = Field(default_factory=list)
    biggest_impact: list[TapeBiggestImpactItem] = Field(default_factory=list)
    trend: list[TapeTrendPoint] = Field(default_factory=list)
    sessions: list[BodyMeasurementSessionEntry] = Field(default_factory=list)
    custom_parts: list[TapeCustomPartEntry] = Field(default_factory=list)
    presets: list[TapePresetEntry] = Field(default_factory=list)

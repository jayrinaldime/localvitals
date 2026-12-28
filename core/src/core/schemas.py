"""Pydantic v2 schemas validating all watch protocol structs, configs, and sync stats."""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator


class StrictSchema(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)


class PrimaryCapabilities(StrictSchema):
    temperature_card: bool
    watchface_plate: bool
    heart_rate: bool
    sleep: bool
    female_health: bool
    spo2: bool
    blood_pressure: bool
    one_key_measure: bool
    screen_width: int = Field(ge=0)
    screen_height: int = Field(ge=0)
    new_sleep_0x27: bool
    built_in_gps: bool
    app_measure_0x69: bool
    blood_sugar: bool
    stress: bool
    hrv: bool


class ExtendedCapabilities(StrictSchema):
    screenless: bool
    sedentary_reminder: bool
    drink_reminder: bool
    notifications: bool
    alarm: bool
    dnd: bool
    call_reminder: bool
    ecg: bool
    audio: bool
    meeting_record: bool
    watch_body_battery: bool
    app_start_sport: bool


class DeviceInfoDTO(StrictSchema):
    device_mac: str = Field(min_length=11, max_length=32)
    name: str | None = None
    os_ble_address: str | None = None
    firmware_rev: str | None = None
    hardware_rev: str | None = None
    cap_primary_hex: str | None = None
    cap_extended_hex: str | None = None
    primary_caps: PrimaryCapabilities | None = None
    extended_caps: ExtendedCapabilities | None = None


class BatteryReadingDTO(StrictSchema):
    device_mac: str
    recorded_ts_utc: int = Field(ge=0)
    level_pct: int = Field(ge=0, le=100)
    is_charging: bool
    source: Literal["poll", "push", "zepp_helio"] = "poll"


class HRConfigDTO(StrictSchema):
    enabled: bool
    interval_min: int = Field(ge=5, le=60)
    min_supported_interval: int = Field(default=5, ge=1, le=60)
    low_hr_threshold: int = Field(default=0, ge=0, le=220)
    high_hr_threshold: int = Field(default=0, ge=0, le=240)
    warning_switch: int = Field(default=0, ge=0, le=2)
    raw_hex: str = ""


class SimpleSensorConfigDTO(StrictSchema):
    enabled: bool
    interval_min: int | None = Field(default=None, ge=1, le=120)
    flag: int = 0
    raw_hex: str = ""


class HeartRate5mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=287)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    bpm: int = Field(ge=30, le=240)


class Activity15mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=95)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    steps: int = Field(ge=0)
    calories: int = Field(ge=0)
    distance_m: int = Field(ge=0)


class DailyActivitySummaryDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    total_steps: int = Field(ge=0)
    running_steps: int = Field(ge=0)
    calories: int = Field(ge=0)
    distance_m: int = Field(ge=0)
    active_seconds: int = Field(ge=0)
    updated_utc: int = Field(ge=0)


class SpO2HourlyDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    hour_index: int = Field(ge=0, le=23)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    min_spo2: int = Field(ge=70, le=100)
    max_spo2: int = Field(ge=70, le=100)

    @model_validator(mode="after")
    def _ensure_min_le_max(self) -> SpO2HourlyDTO:
        if self.min_spo2 > self.max_spo2:
            raise ValueError(f"min_spo2 ({self.min_spo2}) > max_spo2 ({self.max_spo2})")
        return self


class Stress30mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=47)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    stress_value: int = Field(ge=1, le=100)


class HRV30mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=47)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    hrv_ms: int = Field(ge=1, le=255)


class SleepSegmentDTO(StrictSchema):
    seq_index: int = Field(ge=0)
    stage: Literal["deep", "light", "rem", "awake", "nap"]
    raw_stage_code: int = Field(ge=0, le=255)
    start_ts_utc: int = Field(ge=0)
    duration_min: int = Field(ge=0)


class SleepSessionDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    is_nap: bool
    start_ts_utc: int = Field(ge=0)
    end_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    total_min: int = Field(ge=0)
    deep_min: int = Field(ge=0)
    light_min: int = Field(ge=0)
    rem_min: int = Field(ge=0)
    awake_min: int = Field(ge=0)
    protocol_version: Literal["bigdata_0x27", "bigdata_0x3e", "legacy_0x44", "zepp_gdsp_0x48"]
    segments_sha256: str = Field(min_length=64, max_length=64)
    segments: list[SleepSegmentDTO]

    @model_validator(mode="after")
    def _ensure_order(self) -> SleepSessionDTO:
        if self.end_ts_utc < self.start_ts_utc:
            raise ValueError("end_ts_utc cannot be earlier than start_ts_utc")
        return self


class PointMeasurementDTO(StrictSchema):
    device_mac: str
    metric_type: Literal["hr", "spo2", "stress", "hrv"]
    measured_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    value: float = Field(gt=0)
    source: Literal["manual_history", "live_ble", "push_alert"]


class DeviceAlertDTO(StrictSchema):
    device_mac: str
    alert_type: Literal["low_battery", "high_hr", "drink_water", "sedentary", "afib", "osa"]
    triggered_ts_utc: int = Field(ge=0)
    value: float | None = None
    message: str


class HeartRate1mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    minute_index: int = Field(ge=0, le=1439)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    avg_bpm: int = Field(ge=30, le=240)
    min_bpm: int = Field(ge=30, le=240)
    max_bpm: int = Field(ge=30, le=240)
    sample_count: int = Field(default=1, ge=1)

    @model_validator(mode="after")
    def _ensure_min_le_max(self) -> HeartRate1mDTO:
        if self.min_bpm > self.max_bpm:
            raise ValueError(f"min_bpm ({self.min_bpm}) > max_bpm ({self.max_bpm})")
        return self


class HeartRate1sBlockDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=287)
    start_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(default=0, ge=-840, le=840)
    sample_count: int = Field(ge=1, le=300)
    bpm_blob: bytes = Field(min_length=1, max_length=300)


class Activity1mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    minute_index: int = Field(ge=0, le=1439)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    steps: int = Field(default=0, ge=0)
    intensity: int = Field(default=0, ge=0)
    category_raw: int = Field(default=0, ge=0, le=255)
    wear_state: Literal["worn", "nonwear", "charging", "sleep"] = "worn"


class SpO2ReadingDTO(StrictSchema):
    device_mac: str
    measured_ts_utc: int = Field(ge=0)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    tz_offset_min: int = Field(default=0, ge=-840, le=840)
    spo2_pct: int = Field(ge=70, le=100)
    source: Literal["allday_5m", "osa_overnight", "spot"] = "allday_5m"


class Stress1mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    minute_index: int = Field(ge=0, le=1439)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    stress_value: int = Field(ge=1, le=100)


class SkinTemperature1mDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    minute_index: int = Field(ge=0, le=1439)
    bucket_ts_utc: int = Field(ge=0)
    tz_offset_min: int = Field(ge=-840, le=840)
    temp_c: float = Field(ge=20.0, le=45.0)
    flags: int = Field(default=0, ge=0)


class SleepRespiratoryRateDTO(StrictSchema):
    device_mac: str
    measured_ts_utc: int = Field(ge=0)
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    tz_offset_min: int = Field(default=0, ge=-840, le=840)
    breaths_per_min: float = Field(gt=0.0, le=80.0)
    is_event: bool = False
    snr: int | None = None


class DailyReadinessMetricDTO(StrictSchema):
    device_mac: str
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    resting_hr_bpm: int | None = Field(default=None, ge=30, le=240)
    max_exercise_hr_bpm: int | None = Field(default=None, ge=30, le=240)
    pai_score: float | None = Field(default=None, ge=0.0)
    biocharge_score: int | None = Field(default=None, ge=0, le=100)
    overnight_hrv_rmssd: float | None = Field(default=None, ge=0.0)
    overnight_hrv_sdnn: float | None = Field(default=None, ge=0.0)
    osa_odi: float | None = Field(default=None, ge=0.0)
    osa_score: int | None = Field(default=None, ge=0, le=100)
    afib_event_count: int | None = Field(default=None, ge=0)
    avg_skin_temp_c: float | None = Field(default=None, ge=20.0, le=45.0)
    skin_temp_delta_c: float | None = Field(default=None, ge=-15.0, le=15.0)
    updated_utc: int = Field(ge=0)


class DeviceAlarmDTO(StrictSchema):
    device_mac: str
    alarm_slot: int = Field(ge=0, le=255)
    hour: int = Field(ge=0, le=23)
    minute: int = Field(ge=0, le=59)
    repeat_mask: int = Field(default=0, ge=0)
    enabled: bool = True
    snooze: bool = False
    title: str = Field(default="", max_length=64)
    desired_state_json: str | None = None
    applied_utc: int | None = Field(default=None, ge=0)
    updated_utc: int = Field(ge=0)
    deleted_utc: int | None = Field(default=None, ge=0)


class EnergyScore5mDTO(StrictSchema):
    user_id: int
    local_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    slot_index: int = Field(ge=0, le=287)
    score: int = Field(ge=1, le=100)
    delta: float
    driver: str
    computed_utc: int = Field(ge=0)


class PushEventDTO(StrictSchema):
    cmd_id: int
    subtype: int
    raw_hex: str
    battery_pct: int | None = None
    is_charging: bool | None = None
    high_hr_bpm: int | None = None
    event_name: str


class WriteStats(StrictSchema):
    domain: str
    fetched_raw: int = Field(ge=0)
    valid_records: int = Field(ge=0)
    skipped_invalid: int = Field(ge=0)
    inserted: int = Field(ge=0)
    updated: int = Field(ge=0)
    unchanged: int = Field(ge=0)
    payload_sha256: str | None = None

    @model_validator(mode="after")
    def _verify_accounting(self) -> WriteStats:
        if self.inserted + self.updated + self.unchanged != self.valid_records:
            raise ValueError(
                f"Accounting invariant violated for {self.domain}: "
                f"inserted({self.inserted}) + updated({self.updated}) "
                f"+ unchanged({self.unchanged}) != valid_records({self.valid_records})"
            )
        return self

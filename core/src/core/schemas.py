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
    source: Literal["poll", "push"] = "poll"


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
    alert_type: Literal["low_battery", "high_hr", "drink_water", "sedentary"]
    triggered_ts_utc: int = Field(ge=0)
    value: float | None = None
    message: str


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
                f"inserted({self.inserted}) + updated({self.updated}) + unchanged({self.unchanged}) "
                f"!= valid_records({self.valid_records})"
            )
        return self

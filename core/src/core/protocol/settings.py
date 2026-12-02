"""Sensor configuration codecs: 0x16 HR, 0x2C SpO2, 0x36 Stress, 0x38 HRV."""

from __future__ import annotations

from typing import Any

from core.schemas import HRConfigDTO, SimpleSensorConfigDTO

VALID_HR_INTERVALS = (5, 10, 15, 20, 30, 60)

CONFIG_KEY_HR = "hr_continuous"
CONFIG_KEY_SPO2 = "spo2_timed"
CONFIG_KEY_STRESS = "stress_continuous"
CONFIG_KEY_HRV = "hrv_continuous"

ALL_SENSOR_CONFIG_KEYS = (
    CONFIG_KEY_HR,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
    CONFIG_KEY_HRV,
)


def hr_configs_match(desired: dict[str, Any], actual: dict[str, Any]) -> bool:
    """Compare writable fields of desired vs actual 0x16 HR config."""
    desired_warn = int(desired.get("warning_switch", 0)) == 1
    actual_warn = int(actual.get("warning_switch", 0)) == 1
    return (
        bool(desired.get("enabled")) == bool(actual.get("enabled"))
        and int(desired.get("interval_min", 10)) == int(actual.get("interval_min", 10))
        and int(desired.get("low_hr_threshold", 0)) == int(actual.get("low_hr_threshold", 0))
        and int(desired.get("high_hr_threshold", 0)) == int(actual.get("high_hr_threshold", 0))
        and desired_warn == actual_warn
    )


def simple_configs_match(desired: dict[str, Any], actual: dict[str, Any]) -> bool:
    """Compare writable fields of desired vs actual simple ON/OFF sensor config."""
    return bool(desired.get("enabled")) == bool(actual.get("enabled"))


def sensor_configs_match(
    config_key: str,
    desired: dict[str, Any],
    actual: dict[str, Any],
) -> bool:
    """Return True if the watch's actual sensor config matches the desired config."""
    if config_key == CONFIG_KEY_HR:
        return hr_configs_match(desired, actual)
    return simple_configs_match(desired, actual)


def parse_hr_config(payload_14b: bytes) -> HRConfigDTO:
    b = payload_14b
    interval = b[2] if b[2] in VALID_HR_INTERVALS else max(5, min(60, b[2] or 10))
    return HRConfigDTO(
        enabled=b[1] == 1,
        interval_min=interval,
        min_supported_interval=b[3] or 5,
        low_hr_threshold=b[4],
        high_hr_threshold=b[5],
        warning_switch=b[6],
        raw_hex=b.hex(),
    )


def build_hr_config_write(cfg: HRConfigDTO) -> bytes:
    if cfg.interval_min not in VALID_HR_INTERVALS:
        raise ValueError(f"HR interval must be one of {VALID_HR_INTERVALS}, got {cfg.interval_min}")
    # Per HealthyCheckActivity / AbstractC2180b: 0x01 = ON, 0x02 = OFF
    return bytes(
        [
            0x02,
            0x01 if cfg.enabled else 0x02,
            cfg.interval_min,
            cfg.min_supported_interval,
            cfg.low_hr_threshold,
            cfg.high_hr_threshold,
            cfg.warning_switch,
        ]
    )


def parse_spo2_config(payload_14b: bytes) -> SimpleSensorConfigDTO:
    return SimpleSensorConfigDTO(enabled=payload_14b[1] == 1, raw_hex=payload_14b.hex())


def build_spo2_config_write(enabled: bool) -> bytes:
    return bytes([0x02, 0x01 if enabled else 0x00])


def parse_stress_config(payload_14b: bytes) -> SimpleSensorConfigDTO:
    return SimpleSensorConfigDTO(enabled=payload_14b[1] == 1, raw_hex=payload_14b.hex())


def build_stress_config_write(enabled: bool) -> bytes:
    return bytes([0x02, 0x01 if enabled else 0x00])


def parse_hrv_config(payload_14b: bytes) -> SimpleSensorConfigDTO:
    interval = payload_14b[3] or 30
    return SimpleSensorConfigDTO(
        enabled=payload_14b[1] == 1,
        flag=payload_14b[2],
        interval_min=interval,
        raw_hex=payload_14b.hex(),
    )


def build_hrv_config_write(enabled: bool) -> bytes:
    return bytes([0x02, 0x01 if enabled else 0x00])

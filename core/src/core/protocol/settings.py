"""Sensor configuration codecs: 0x16 HR, 0x2C SpO2, 0x36 Stress, 0x38 HRV."""

from __future__ import annotations

from core.schemas import HRConfigDTO, SimpleSensorConfigDTO

VALID_HR_INTERVALS = (5, 10, 15, 20, 30, 60)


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

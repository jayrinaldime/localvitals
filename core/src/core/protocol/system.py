"""System protocol codecs: 0x01 time/caps, 0x3C extended caps, 0x03 battery, 0x50 find device."""

from __future__ import annotations

import datetime
import time

from core.protocol.bcd import to_bcd
from core.schemas import (
    BatteryReadingDTO,
    ExtendedCapabilities,
    PrimaryCapabilities,
)


def build_set_time_payload(
    now_local: datetime.datetime | None = None,
    lang_id: int = 1,
) -> bytes:
    now = now_local or datetime.datetime.now().astimezone()
    tz_hours = (now.utcoffset().total_seconds() if now.utcoffset() else 0.0) / 3600.0
    tz_byte = int((((tz_hours + 24.0) % 24.0) * 2.0) + 1.0) & 0xFF
    return bytes(
        [
            to_bcd(now.year % 2000),
            to_bcd(now.month),
            to_bcd(now.day),
            to_bcd(now.hour),
            to_bcd(now.minute),
            to_bcd(now.second),
            lang_id & 0xFF,
            tz_byte,
        ]
    )


def parse_primary_caps(payload_14b: bytes) -> PrimaryCapabilities:
    b = payload_14b
    return PrimaryCapabilities(
        temperature_card=b[0] == 1,
        watchface_plate=bool(b[1] & 0x01),
        heart_rate=(b[1] & 0x40) == 0,
        sleep=(b[1] & 0x80) == 0,
        female_health=bool(b[2] & 0x01),
        spo2=bool(b[3] & 0x02),
        blood_pressure=bool(b[3] & 0x04),
        one_key_measure=bool(b[3] & 0x10),
        screen_width=int.from_bytes(b[4:6], "little"),
        screen_height=int.from_bytes(b[6:8], "little"),
        new_sleep_0x27=b[8] == 1,
        built_in_gps=bool(b[10] & 0x08),
        app_measure_0x69=bool(b[10] & 0x20),
        blood_sugar=bool(b[11] & 0x80),
        stress=bool(b[13] & 0x10),
        hrv=bool(b[13] & 0x20),
    )


def parse_extended_caps(payload_14b: bytes) -> ExtendedCapabilities:
    b = payload_14b
    return ExtendedCapabilities(
        screenless=bool(b[1] & 0x40),
        sedentary_reminder=bool(b[3] & 0x04),
        drink_reminder=bool(b[3] & 0x08),
        notifications=bool(b[3] & 0x20),
        alarm=bool(b[6] & 0x40),
        dnd=bool(b[6] & 0x80),
        call_reminder=bool(b[7] & 0x02),
        ecg=bool(b[9] & 0x02),
        audio=bool(b[9] & 0x10),
        meeting_record=bool(b[9] & 0x20),
        watch_body_battery=bool(b[9] & 0x40),
        app_start_sport=bool(b[11] & 0x01),
    )


def parse_battery_response(
    device_mac: str,
    payload_14b: bytes,
    recorded_ts_utc: int | None = None,
) -> BatteryReadingDTO:
    return BatteryReadingDTO(
        device_mac=device_mac,
        recorded_ts_utc=recorded_ts_utc if recorded_ts_utc is not None else int(time.time()),
        level_pct=payload_14b[0],
        is_charging=payload_14b[1] == 1,
        source="poll",
    )

"""Host-side alert evaluation (low battery <= 10%, elevated HR push alerts)."""

from __future__ import annotations

import time

from core.config import LOW_BATTERY_THRESHOLD_PCT
from core.schemas import BatteryReadingDTO, DeviceAlertDTO, PushEventDTO


def evaluate_low_battery(reading: BatteryReadingDTO) -> DeviceAlertDTO | None:
    """Trigger low battery alert when level <= 10% and not charging (matches sb/d.java)."""
    if reading.is_charging or reading.level_pct > LOW_BATTERY_THRESHOLD_PCT:
        return None
    return DeviceAlertDTO(
        device_mac=reading.device_mac,
        alert_type="low_battery",
        triggered_ts_utc=reading.recorded_ts_utc,
        value=float(reading.level_pct),
        message=(
            f"Watch battery is low ({reading.level_pct}%, not charging). " f"Please charge soon."
        ),
    )


def evaluate_push_alert(
    device_mac: str,
    event: PushEventDTO,
    now_utc: int | None = None,
) -> DeviceAlertDTO | None:
    ts = now_utc if now_utc is not None else int(time.time())
    if event.event_name == "high_hr_alert" and event.high_hr_bpm is not None:
        return DeviceAlertDTO(
            device_mac=device_mac,
            alert_type="high_hr",
            triggered_ts_utc=ts,
            value=float(event.high_hr_bpm),
            message=f"Elevated heart rate alert from watch: {event.high_hr_bpm} bpm.",
        )
    if event.event_name == "drink_water_reminder":
        return DeviceAlertDTO(
            device_mac=device_mac,
            alert_type="drink_water",
            triggered_ts_utc=ts,
            message="Drink water reminder from watch.",
        )
    if event.event_name == "sedentary_reminder":
        return DeviceAlertDTO(
            device_mac=device_mac,
            alert_type="sedentary",
            triggered_ts_utc=ts,
            message="Sedentary reminder from watch.",
        )
    return None

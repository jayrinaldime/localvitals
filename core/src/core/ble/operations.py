"""Interactive BLE device operations: factory reset (0xFF) and prior-history probing."""

from __future__ import annotations

import datetime
import logging
from dataclasses import dataclass

logger = logging.getLogger(__name__)

from core.ble.transport import WatchTransportProtocol
from core.protocol.activity import StepDetailsCollector, build_step_details_payload
from core.protocol.constants import (
    CMD_FACTORY_RESET,
    CMD_HR_HISTORY,
    CMD_STEP_DETAILS,
)
from core.protocol.heart_rate import HeartRate5mCollector, build_hr_history_payload
from core.sync.timestamps import current_local_context, date_for_day_offset


@dataclass(slots=True)
class HistoryProbeResult:
    device_mac: str
    reachable: bool
    has_prior_data: bool = False
    days_detected: int = 0
    earliest_date: str | None = None
    error: str | None = None


async def factory_reset_watch(transport: WatchTransportProtocol) -> bytes:
    """Send destructive BLE factory reset command (0xFF) to wipe on-device rolling data."""
    return await transport.send_16b_fire_and_forget(CMD_FACTORY_RESET, b"")


async def probe_watch_history_days(
    transport: WatchTransportProtocol,
    device_mac: str,
    *,
    max_probe_days: int = 7,
    now_local: datetime.datetime | None = None,
) -> HistoryProbeResult:
    """Inspect a watch's stored HR/step history to check if it holds > 1 day of prior data.

    Day offset 0 = today; day offsets >= 1 represent prior calendar days.
    If any day_offset >= 1 contains valid HR or step records, `has_prior_data` is True.
    """
    anchor_date, tz_offset_min, _ = current_local_context(now_local)
    dates_with_data: set[str] = set()

    for day_offset in range(max(2, max_probe_days)):
        target_date = date_for_day_offset(anchor_date, day_offset)
        found_day = False

        # Probe 5-min HR history (0x15)
        try:
            hr_collector = HeartRate5mCollector(device_mac, target_date, day_offset, tz_offset_min)
            await transport.send_16b_multi(
                CMD_HR_HISTORY,
                build_hr_history_payload(target_date, tz_offset_min),
                hr_collector.feed,
                timeout=6.0,
            )
            valid_hr, _, _ = hr_collector.finalize()
            if valid_hr:
                found_day = True
        except Exception as exc:
            logger.debug("HR probe failed for day_offset=%s: %s", day_offset, exc)

        # Fallback probe 15-min step details (0x43) if HR was empty
        if not found_day:
            try:
                step_collector = StepDetailsCollector(device_mac, tz_offset_min)
                await transport.send_16b_multi(
                    CMD_STEP_DETAILS,
                    build_step_details_payload(day_offset),
                    step_collector.feed,
                    timeout=6.0,
                )
                if any(r.steps > 0 for r in step_collector.records):
                    found_day = True
            except Exception as exc:
                logger.debug("Step probe failed for day_offset=%s: %s", day_offset, exc)

        if found_day:
            dates_with_data.add(target_date.isoformat())
        elif day_offset >= 2:
            # Stop early once we hit an empty day past yesterday
            break

    sorted_dates = sorted(dates_with_data)
    prior_dates = [d for d in sorted_dates if d < anchor_date.isoformat()]
    return HistoryProbeResult(
        device_mac=device_mac,
        reachable=True,
        has_prior_data=len(prior_dates) > 0 or len(sorted_dates) > 1,
        days_detected=len(sorted_dates),
        earliest_date=sorted_dates[0] if sorted_dates else None,
    )

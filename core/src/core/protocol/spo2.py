"""Blood Oxygen (SpO2) BigData codecs: 0x2A hourly min/max & 0x49 manual history."""

from __future__ import annotations

import datetime

from pydantic import ValidationError

from core.schemas import PointMeasurementDTO, SpO2HourlyDTO
from core.sync.timestamps import date_for_day_offset, slot_to_utc_ts


def parse_hourly_spo2(
    device_mac: str,
    payload: bytes,
    anchor_date: datetime.date,
    tz_offset_min: int,
) -> tuple[list[SpO2HourlyDTO], int, int]:
    """Parse BigData 0x2A payload (N x 49-byte day records, per e8/B.java:270-306)."""
    num_days = len(payload) // 49
    valid: list[SpO2HourlyDTO] = []
    fetched_raw = 0
    skipped = 0

    for d in range(num_days):
        rec = payload[d * 49 : (d + 1) * 49]
        day_offset = rec[0]
        target_date = date_for_day_offset(anchor_date, day_offset)
        for hour in range(24):
            max_v = rec[1 + hour * 2]
            min_v = rec[2 + hour * 2]
            fetched_raw += 1
            if max_v == 0 and min_v == 0:
                skipped += 1
                continue
            lo = min(min_v, max_v) if (min_v > 0 and max_v > 0) else (min_v or max_v)
            hi = max(min_v, max_v)
            try:
                valid.append(
                    SpO2HourlyDTO(
                        device_mac=device_mac,
                        local_date=target_date.isoformat(),
                        hour_index=hour,
                        bucket_ts_utc=slot_to_utc_ts(target_date, hour, 60, tz_offset_min),
                        tz_offset_min=tz_offset_min,
                        min_spo2=lo,
                        max_spo2=hi,
                    )
                )
            except ValidationError:
                skipped += 1

    return valid, fetched_raw, skipped


def parse_manual_spo2(
    device_mac: str,
    payload: bytes,
    anchor_date: datetime.date,
    tz_offset_min: int,
) -> tuple[list[PointMeasurementDTO], int, int]:
    """Parse BigData 0x49 manual SpO2 payload (per O6/i.java:53-68)."""
    if len(payload) < 4:
        return [], 0, 0
    day_offset = payload[0]
    target_date = date_for_day_offset(anchor_date, day_offset)
    body = payload[1:]
    count = len(body) // 3
    valid: list[PointMeasurementDTO] = []
    skipped = 0

    for i in range(count):
        minute_of_day = int.from_bytes(body[i * 3 : i * 3 + 2], "little")
        spo2 = body[i * 3 + 2]
        if not (70 <= spo2 <= 100) or minute_of_day >= 1440:
            skipped += 1
            continue
        ts_utc = slot_to_utc_ts(target_date, minute_of_day, 1, tz_offset_min)
        valid.append(
            PointMeasurementDTO(
                device_mac=device_mac,
                metric_type="spo2",
                measured_ts_utc=ts_utc,
                tz_offset_min=tz_offset_min,
                value=float(spo2),
                source="manual_history",
            )
        )
    return valid, count, skipped

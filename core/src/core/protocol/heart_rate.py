"""Heart Rate protocol codecs: 0x15 (5-min history) & BigData 0x28 (manual HR)."""

from __future__ import annotations

import datetime

from pydantic import ValidationError

from core.schemas import HeartRate5mDTO, PointMeasurementDTO
from core.sync.timestamps import (
    date_for_day_offset,
    local_midnight_query_ts,
    slot_to_utc_ts,
)


def build_hr_history_payload(target_date: datetime.date, tz_offset_min: int) -> bytes:
    return local_midnight_query_ts(target_date, tz_offset_min).to_bytes(4, "little")


class HeartRate5mCollector:
    """Multi-packet collector for cmd 0x15 (288 x 5-min samples/day)."""

    def __init__(
        self,
        device_mac: str,
        target_date: datetime.date,
        day_offset: int,
        tz_offset_min: int,
    ) -> None:
        self.device_mac = device_mac
        self.target_date = target_date
        self.day_offset = day_offset
        self.tz_offset_min = tz_offset_min
        self.total_packets = 0
        self.interval_min = 5
        self.raw_samples: list[int] = []

    def feed(self, payload_14b: bytes) -> bool:
        idx = payload_14b[0]
        if idx == 0xFF:
            return False
        if idx == 0x00:
            self.total_packets = payload_14b[1]
            self.interval_min = payload_14b[2] or 5
            return True
        if idx == 0x01:
            self.raw_samples.extend(payload_14b[5:14])
            return True
        self.raw_samples.extend(payload_14b[1:14])
        if self.total_packets > 0 and idx == self.total_packets - 1:
            return False
        if self.day_offset == 0 and idx == 23:
            return False
        return True

    def finalize(self) -> tuple[list[HeartRate5mDTO], int, int]:
        """Return (valid_records, fetched_raw, skipped_invalid)."""
        clipped = self.raw_samples[:288]
        valid: list[HeartRate5mDTO] = []
        skipped = 0
        for slot, bpm in enumerate(clipped):
            if bpm == 0:
                skipped += 1
                continue
            try:
                valid.append(
                    HeartRate5mDTO(
                        device_mac=self.device_mac,
                        local_date=self.target_date.isoformat(),
                        slot_index=slot,
                        bucket_ts_utc=slot_to_utc_ts(
                            self.target_date, slot, self.interval_min, self.tz_offset_min
                        ),
                        tz_offset_min=self.tz_offset_min,
                        bpm=bpm,
                    )
                )
            except ValidationError:
                skipped += 1
        return valid, len(clipped), skipped


def parse_manual_hr_payload(
    device_mac: str,
    payload: bytes,
    anchor_date: datetime.date,
    tz_offset_min: int,
) -> tuple[list[PointMeasurementDTO], int, int]:
    """Parse BigData 0x28 manual HR payload if present (dayOffset + 3-byte (min_u16_le, bpm) rows)."""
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
        bpm = body[i * 3 + 2]
        if not (30 <= bpm <= 240) or minute_of_day >= 1440:
            skipped += 1
            continue
        ts_utc = slot_to_utc_ts(target_date, minute_of_day, 1, tz_offset_min)
        valid.append(
            PointMeasurementDTO(
                device_mac=device_mac,
                metric_type="hr",
                measured_ts_utc=ts_utc,
                tz_offset_min=tz_offset_min,
                value=float(bpm),
                source="manual_history",
            )
        )
    return valid, count, skipped

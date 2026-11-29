"""Stress (0x37) and HRV (0x39) 30-minute history multi-packet collectors."""

from __future__ import annotations

import datetime

from pydantic import ValidationError

from core.schemas import HRV30mDTO, Stress30mDTO
from core.sync.timestamps import date_for_day_offset, slot_to_utc_ts


class Series30mCollector:
    """Shared multi-packet collector for cmd 0x37 (Stress) and cmd 0x39 (HRV)."""

    def __init__(self, requested_day_offset: int) -> None:
        self.requested_day_offset = requested_day_offset
        self.resp_day_offset = requested_day_offset
        self.total_packets = 0
        self.interval_min = 30
        self.raw_values: list[int] = []

    def feed(self, payload_14b: bytes) -> bool:
        idx = payload_14b[0]
        if idx == 0xFF:
            return False
        if idx == 0x00:
            self.total_packets = payload_14b[1]
            self.interval_min = payload_14b[2] or 30
            return True
        if idx == 0x01:
            self.resp_day_offset = payload_14b[1]
            self.raw_values.extend(payload_14b[2:14])
            return True
        self.raw_values.extend(payload_14b[1:14])
        if self.total_packets > 0 and idx == self.total_packets - 1:
            return False
        return True

    def to_stress_records(
        self,
        device_mac: str,
        anchor_date: datetime.date,
        tz_offset_min: int,
    ) -> tuple[list[Stress30mDTO], int, int]:
        max_slots = min(48, max(1, 1440 // self.interval_min))
        clipped = self.raw_values[:max_slots]
        target_date = date_for_day_offset(anchor_date, self.resp_day_offset)
        valid: list[Stress30mDTO] = []
        skipped = 0
        for slot, val in enumerate(clipped):
            if val == 0:
                skipped += 1
                continue
            try:
                valid.append(
                    Stress30mDTO(
                        device_mac=device_mac,
                        local_date=target_date.isoformat(),
                        slot_index=slot,
                        bucket_ts_utc=slot_to_utc_ts(
                            target_date, slot, self.interval_min, tz_offset_min
                        ),
                        tz_offset_min=tz_offset_min,
                        stress_value=val,
                    )
                )
            except ValidationError:
                skipped += 1
        return valid, len(clipped), skipped

    def to_hrv_records(
        self,
        device_mac: str,
        anchor_date: datetime.date,
        tz_offset_min: int,
    ) -> tuple[list[HRV30mDTO], int, int]:
        max_slots = min(48, max(1, 1440 // self.interval_min))
        clipped = self.raw_values[:max_slots]
        target_date = date_for_day_offset(anchor_date, self.resp_day_offset)
        valid: list[HRV30mDTO] = []
        skipped = 0
        for slot, val in enumerate(clipped):
            if val == 0:
                skipped += 1
                continue
            try:
                valid.append(
                    HRV30mDTO(
                        device_mac=device_mac,
                        local_date=target_date.isoformat(),
                        slot_index=slot,
                        bucket_ts_utc=slot_to_utc_ts(
                            target_date, slot, self.interval_min, tz_offset_min
                        ),
                        tz_offset_min=tz_offset_min,
                        hrv_ms=val,
                    )
                )
            except ValidationError:
                skipped += 1
        return valid, len(clipped), skipped

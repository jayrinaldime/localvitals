"""Activity protocol codecs: 0x48 daily totals & 0x43 15-minute step/cal/dist buckets."""

from __future__ import annotations

import datetime
import time

from pydantic import ValidationError

from core.protocol.bcd import from_bcd
from core.schemas import Activity15mDTO, DailyActivitySummaryDTO
from core.sync.timestamps import slot_to_utc_ts


def parse_today_totals(
    device_mac: str,
    payload_14b: bytes,
    local_date: datetime.date,
    updated_utc: int | None = None,
) -> DailyActivitySummaryDTO:
    b = payload_14b
    return DailyActivitySummaryDTO(
        device_mac=device_mac,
        local_date=local_date.isoformat(),
        total_steps=int.from_bytes(b[0:3], "big"),
        running_steps=int.from_bytes(b[3:6], "big"),
        calories=int.from_bytes(b[6:9], "big"),
        distance_m=int.from_bytes(b[9:12], "big"),
        active_seconds=int.from_bytes(b[12:14], "big") * 60,
        updated_utc=updated_utc if updated_utc is not None else int(time.time()),
    )


def build_step_details_payload(day_offset: int) -> bytes:
    return bytes([day_offset & 0xFF, 0x0F, 0x00, 0x5F, 0x01])


class StepDetailsCollector:
    """Multi-packet collector & Pydantic validator for cmd 0x43 (15-min activity buckets)."""

    def __init__(self, device_mac: str, tz_offset_min: int) -> None:
        self.device_mac = device_mac
        self.tz_offset_min = tz_offset_min
        self.pkt_count = 0
        self.cal_x10 = False
        self.fetched_raw = 0
        self.skipped_invalid = 0
        self.records: list[Activity15mDTO] = []

    def feed(self, payload_14b: bytes) -> bool:
        b = payload_14b
        if self.pkt_count == 0 and b[0] == 0xFF:
            return False
        if self.pkt_count == 0 and b[0] == 0xF0:
            self.cal_x10 = b[2] == 1
            self.pkt_count += 1
            return True

        self.fetched_raw += 1
        year = from_bcd(b[0]) + 2000
        month = from_bcd(b[1])
        day = from_bcd(b[2])
        slot = b[3]
        pkt_idx = b[4]
        total_pkts = b[5]
        calories = int.from_bytes(b[6:8], "little") * (10 if self.cal_x10 else 1)
        steps = int.from_bytes(b[8:10], "little")
        distance_m = int.from_bytes(b[10:12], "little")

        try:
            rec_date = datetime.date(year, month, day)
            dto = Activity15mDTO(
                device_mac=self.device_mac,
                local_date=rec_date.isoformat(),
                slot_index=slot,
                bucket_ts_utc=slot_to_utc_ts(rec_date, slot, 15, self.tz_offset_min),
                tz_offset_min=self.tz_offset_min,
                steps=steps,
                calories=calories,
                distance_m=distance_m,
            )
            self.records.append(dto)
        except (ValueError, ValidationError):
            self.skipped_invalid += 1

        self.pkt_count += 1
        return pkt_idx != total_pkts - 1

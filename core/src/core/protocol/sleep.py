"""Sleep & Nap BigData codecs (0x27 main sleep, 0x3E naps)."""

from __future__ import annotations

import datetime
import hashlib
import json

from pydantic import ValidationError

from core.protocol.constants import SLEEP_STAGE_NAMES
from core.schemas import SleepSegmentDTO, SleepSessionDTO
from core.sync.timestamps import date_for_day_offset


def parse_sleep_bigdata(
    device_mac: str,
    payload: bytes,
    anchor_date: datetime.date,
    tz_offset_min: int,
    is_nap: bool = False,
) -> tuple[list[SleepSessionDTO], int, int]:
    """Parse BigData 0x27 / 0x3E payload into validated SleepSessionDTO records.

    Per O6/k.java:456,470 and O6/n.java:128-250:
      payload[0] = header/day_count
      blocks start at payload[1]:
        block[0]    = day_offset
        block[1]    = data_len (total block size = data_len + 2)
        block[2..3] = start_min (u16 LE)
        block[4..5] = end_min (u16 LE)
        block[6..]  = (stage_code, duration_min) pairs
    """
    if len(payload) < 2:
        return [], 0, 0

    tz = datetime.timezone(datetime.timedelta(minutes=tz_offset_min))
    protocol_ver = "bigdata_0x3e" if is_nap else "bigdata_0x27"
    sessions: list[SleepSessionDTO] = []
    fetched_raw = 0
    skipped = 0

    pos = 1
    while pos + 2 <= len(payload):
        day_offset = payload[pos]
        data_len = payload[pos + 1]
        block_len = data_len + 2
        if pos + block_len > len(payload) or block_len < 6:
            break
        block = payload[pos : pos + block_len]
        pos += block_len
        fetched_raw += 1

        end_min = int.from_bytes(block[4:6], "little")
        raw_pairs: list[tuple[int, int]] = []
        raw_segs = block[6:]
        for i in range(0, len(raw_segs) - 1, 2):
            raw_pairs.append((raw_segs[i], raw_segs[i + 1]))

        total_min = sum(dur for _, dur in raw_pairs)
        if total_min == 0:
            skipped += 1
            continue

        wake_date = date_for_day_offset(anchor_date, day_offset)
        end_dt = datetime.datetime.combine(
            wake_date, datetime.time.min, tzinfo=tz
        ) + datetime.timedelta(minutes=end_min)
        start_dt = end_dt - datetime.timedelta(minutes=total_min)
        start_ts = int(start_dt.timestamp())
        end_ts = int(end_dt.timestamp())

        segments: list[SleepSegmentDTO] = []
        cursor_ts = start_ts
        deep_min = light_min = rem_min = awake_min = 0
        for seq_idx, (stage_code, dur) in enumerate(raw_pairs):
            stage_name = (
                "nap"
                if (is_nap and stage_code != 0)
                else SLEEP_STAGE_NAMES.get(stage_code, "light")
            )
            if stage_name == "deep":
                deep_min += dur
            elif stage_name == "light":
                light_min += dur
            elif stage_name == "rem":
                rem_min += dur
            elif stage_name == "awake":
                awake_min += dur
            segments.append(
                SleepSegmentDTO(
                    seq_index=seq_idx,
                    stage=stage_name,  # type: ignore[arg-type]
                    raw_stage_code=stage_code,
                    start_ts_utc=cursor_ts,
                    duration_min=dur,
                )
            )
            cursor_ts += dur * 60

        hash_input = json.dumps(
            [
                [s.seq_index, s.stage, s.raw_stage_code, s.start_ts_utc, s.duration_min]
                for s in segments
            ],
            separators=(",", ":"),
        ).encode("utf-8")
        seg_hash = hashlib.sha256(hash_input).hexdigest()

        try:
            sessions.append(
                SleepSessionDTO(
                    device_mac=device_mac,
                    local_date=wake_date.isoformat(),
                    is_nap=is_nap,
                    start_ts_utc=start_ts,
                    end_ts_utc=end_ts,
                    tz_offset_min=tz_offset_min,
                    total_min=total_min,
                    deep_min=deep_min,
                    light_min=light_min,
                    rem_min=rem_min,
                    awake_min=awake_min,
                    protocol_version=protocol_ver,  # type: ignore[arg-type]
                    segments_sha256=seg_hash,
                    segments=segments,
                )
            )
        except ValidationError:
            skipped += 1

    return sessions, fetched_raw, skipped

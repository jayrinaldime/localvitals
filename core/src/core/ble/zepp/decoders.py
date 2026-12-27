"""Typed Pydantic v2 binary stream decoders for Amazfit Helio Strap (Milestone 1)."""

from __future__ import annotations

import datetime
import struct
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from core.ble.zepp.constants import ZEPP_SLEEP_STAGE_MAP


class _ZeppModel(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)


class ZeppActivityMinute(_ZeppModel):
    ts_utc: int = Field(ge=0)
    category: int = Field(ge=0, le=255)
    base_mode: int = Field(ge=0, le=15)
    intensity: int = Field(ge=0, le=255)
    steps: int = Field(ge=0, le=255)
    hr_bpm: int | None = Field(default=None, ge=30, le=240)
    is_off_wrist: bool = False
    is_charging: bool = False


class ZeppStressMinute(_ZeppModel):
    ts_utc: int = Field(ge=0)
    stress_value: int = Field(ge=1, le=100)


class ZeppSpO2Record(_ZeppModel):
    ts_utc: int = Field(ge=0)
    spo2_pct: int = Field(ge=70, le=100)
    is_auto: bool


class ZeppSleepStageSegment(_ZeppModel):
    start_offset_min: int
    stop_offset_min: int
    raw_mode: int
    stage: Literal["light", "deep", "awake", "rem"]


class ZeppShortSleep(_ZeppModel):
    start_offset_min: int
    stop_offset_min: int
    duration_min: int = Field(ge=0)


class ZeppSleepResult(_ZeppModel):
    ts_utc: int = Field(ge=0)
    belong_time_utc: int = Field(ge=0)
    version: int
    has_main_sleep: bool
    main_start_min: int
    main_end_min: int
    on_bed_min: int
    off_bed_min: int
    avg_hr: int
    sleep_score: int
    rem_min: int
    light_min: int
    deep_min: int
    wake_min: int
    main_stages: list[ZeppSleepStageSegment]
    short_sleeps: list[ZeppShortSleep]
    short_stages: list[ZeppSleepStageSegment]


class ZeppHrvRmssdRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    rmssd_ms: int = Field(ge=1, le=255)


class ZeppHrvSdnnRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    sdnn_ms: int = Field(ge=0)


class ZeppRealtimeActivity(_ZeppModel):
    steps: int = Field(ge=0)
    distance_m: int = Field(ge=0)
    calories_kcal: int = Field(ge=0)


class ZeppBatteryInfo(_ZeppModel):
    level_pct: int = Field(ge=0, le=100)
    is_charging: bool
    last_charge_ts_utc: int | None = None


def decode_activity_0x01(raw: bytes, start_ts_utc: int) -> list[ZeppActivityMinute]:
    """Decode GDSP 0x01 activity stream (8 B/min: category, intensity, steps, hr, extra[4])."""
    records: list[ZeppActivityMinute] = []
    count = len(raw) // 8
    for i in range(count):
        cat, intensity, steps, hr_raw = struct.unpack_from("<BBBB", raw, i * 8)
        base_mode = cat & 0x0F
        hr_bpm = hr_raw if (30 <= hr_raw <= 240) else None
        records.append(
            ZeppActivityMinute(
                ts_utc=start_ts_utc + i * 60,
                category=cat,
                base_mode=base_mode,
                intensity=intensity,
                steps=steps,
                hr_bpm=hr_bpm,
                is_off_wrist=(base_mode == 3),
                is_charging=(base_mode == 6),
            )
        )
    return records


def decode_stress_0x13(raw: bytes, start_ts_utc: int) -> list[ZeppStressMinute]:
    """Decode GDSP 0x13 all-day stress (1 B/min; valid 1..100, 0/0xFF=null)."""
    records: list[ZeppStressMinute] = []
    for i, val in enumerate(raw):
        if 1 <= val <= 100:
            records.append(ZeppStressMinute(ts_utc=start_ts_utc + i * 60, stress_value=val))
    return records


def decode_spo2_0x25(raw: bytes) -> list[ZeppSpO2Record]:
    """Decode GDSP 0x25 SpO2 v2 (1 B version 0x02 + N * 65 B records)."""
    if len(raw) < 66 or raw[0] != 0x02:
        return []
    body = raw[1:]
    count = len(body) // 65
    records: list[ZeppSpO2Record] = []
    for i in range(count):
        off = i * 65
        ts, packed = struct.unpack_from("<IB", body, off)
        is_auto = bool(packed & 0x80)
        spo2_pct = packed & 0x7F
        if 70 <= spo2_pct <= 100 and ts > 0:
            records.append(ZeppSpO2Record(ts_utc=ts, spo2_pct=spo2_pct, is_auto=is_auto))
    return records


def decode_sleep_0x48(raw: bytes) -> list[ZeppSleepResult]:
    """Decode GDSP 0x48 sleep_result (594 B/day)."""
    rec_size = 594
    count = len(raw) // rec_size
    results: list[ZeppSleepResult] = []
    for i in range(count):
        off = i * rec_size
        (
            ts,
            belong_time,
            ver,
            has_main,
            main_start,
            main_end,
            on_bed,
            off_bed,
            _is_rem_sup,
            _is_short_sup,
            _has_short,
            avg_hr,
            sleep_score,
            short_count,
        ) = struct.unpack_from("<IIBBhhhhBBBBBB", raw, off)

        short_sleeps: list[ZeppShortSleep] = []
        pos = off + 24
        for s_idx in range(10):
            s_start, s_stop, s_len = struct.unpack_from("<hhh", raw, pos + s_idx * 6)
            if s_idx < short_count and s_len > 0:
                short_sleeps.append(
                    ZeppShortSleep(
                        start_offset_min=s_start,
                        stop_offset_min=s_stop,
                        duration_min=s_len,
                    )
                )

        pos = off + 84
        main_stage_cnt, short_stage_cnt = struct.unpack_from("<BB", raw, pos)

        def _parse_stages(base_off: int, limit: int) -> list[ZeppSleepStageSegment]:
            segs: list[ZeppSleepStageSegment] = []
            for idx in range(min(limit, 50)):
                st, sp, mode = struct.unpack_from("<hhB", raw, base_off + idx * 5)
                stage_name = ZEPP_SLEEP_STAGE_MAP.get(mode)
                if stage_name is not None and sp > st:
                    segs.append(
                        ZeppSleepStageSegment(
                            start_offset_min=st,
                            stop_offset_min=sp,
                            raw_mode=mode,
                            stage=stage_name,  # type: ignore[arg-type]
                        )
                    )
            return segs

        main_stages = _parse_stages(off + 86, main_stage_cnt)
        short_stages = _parse_stages(off + 336, short_stage_cnt)
        rem_len, light_len, deep_len, wake_len = struct.unpack_from("<hhhh", raw, off + 586)

        results.append(
            ZeppSleepResult(
                ts_utc=ts,
                belong_time_utc=belong_time,
                version=ver,
                has_main_sleep=bool(has_main),
                main_start_min=main_start,
                main_end_min=main_end,
                on_bed_min=on_bed,
                off_bed_min=off_bed,
                avg_hr=avg_hr,
                sleep_score=sleep_score,
                rem_min=max(0, rem_len),
                light_min=max(0, light_len),
                deep_min=max(0, deep_len),
                wake_min=max(0, wake_len),
                main_stages=main_stages,
                short_sleeps=short_sleeps,
                short_stages=short_stages,
            )
        )
    return results


def decode_hrv_0x49(raw: bytes) -> list[ZeppHrvRmssdRecord]:
    """Decode GDSP 0x49 HRV RMSSD (6 B/rec, <IbB>)."""
    records: list[ZeppHrvRmssdRecord] = []
    for i in range(len(raw) // 6):
        ts, tz_q, rmssd = struct.unpack_from("<IbB", raw, i * 6)
        if ts > 0 and 1 <= rmssd <= 255:
            records.append(ZeppHrvRmssdRecord(ts_utc=ts, tz_quarter_hours=tz_q, rmssd_ms=rmssd))
    return records


def decode_hrv_sdnn_0x4e(raw: bytes) -> list[ZeppHrvSdnnRecord]:
    """Decode GDSP 0x4E HRV SDNN (9 B/rec, <bII> — tz_q precedes ts)."""
    records: list[ZeppHrvSdnnRecord] = []
    for i in range(len(raw) // 9):
        tz_q, ts, sdnn = struct.unpack_from("<bII", raw, i * 9)
        if ts > 0:
            records.append(ZeppHrvSdnnRecord(ts_utc=ts, tz_quarter_hours=tz_q, sdnn_ms=sdnn))
    return records


def decode_realtime_activity_mod22(resp: bytes) -> ZeppRealtimeActivity | None:
    """Decode RealtimeActivityModule (Mod 22) response: [0x04, 0x01, len, steps, dist, kcal]."""
    if len(resp) < 15 or resp[0] != 0x04 or resp[1] != 0x01:
        return None
    steps, distance_m, calories_kcal = struct.unpack_from("<III", resp, 3)
    return ZeppRealtimeActivity(
        steps=steps,
        distance_m=distance_m,
        calories_kcal=calories_kcal,
    )


def decode_std_battery_0x2a19(raw: bytes) -> ZeppBatteryInfo | None:
    """Decode standard BLE Battery Level (0x2A19, 1 byte 0..100%)."""
    if not raw:
        return None
    level = min(100, max(0, raw[0]))
    return ZeppBatteryInfo(level_pct=level, is_charging=False)


def decode_huami_battery_00000006(raw: bytes) -> ZeppBatteryInfo | None:
    """Decode Huami 20-byte battery characteristic (00000006)."""
    if len(raw) < 3:
        return None
    level = min(100, max(0, raw[1]))
    is_charging = raw[2] != 0
    last_charge_ts: int | None = None
    if len(raw) >= 18:
        yr, mo, dy, hr, mn, sc = struct.unpack_from("<HBBBBB", raw, 11)
        if 2020 <= yr <= 2100 and 1 <= mo <= 12 and 1 <= dy <= 31:
            try:
                last_charge_ts = int(
                    datetime.datetime(yr, mo, dy, hr, mn, sc, tzinfo=datetime.UTC).timestamp()
                )
            except ValueError:
                last_charge_ts = None
    return ZeppBatteryInfo(
        level_pct=level,
        is_charging=is_charging,
        last_charge_ts_utc=last_charge_ts,
    )


def encode_current_time_0x2a2b(dt: datetime.datetime) -> bytes:
    """Encode 11-byte BLE Current Time (0x2A2B) with quarter-hour timezone offset."""
    if dt.tzinfo is None:
        tz_q = 0
    else:
        offset = dt.utcoffset()
        tz_q = int(offset.total_seconds() // 900) if offset is not None else 0
    # BLE Day of Week: 1=Monday .. 7=Sunday
    dow = dt.isoweekday()
    return struct.pack(
        "<HBBBBBBBBb",
        dt.year,
        dt.month,
        dt.day,
        dt.hour,
        dt.minute,
        dt.second,
        dow,
        0,
        0,
        tz_q,
    )


def decode_current_time_0x2a2b(raw: bytes) -> tuple[datetime.datetime, int]:
    """Decode 11-byte BLE Current Time (0x2A2B) -> (aware datetime, tz_quarter_hours)."""
    if len(raw) < 11:
        raise ValueError(f"Current Time 0x2A2B must be >= 11 bytes, got {len(raw)}")
    yr, mo, dy, hr, mn, sc, _dow, _frac, _reason, tz_q = struct.unpack_from("<HBBBBBBBBb", raw, 0)
    tz = datetime.timezone(datetime.timedelta(minutes=tz_q * 15))
    return datetime.datetime(yr, mo, dy, hr, mn, sc, tzinfo=tz), tz_q

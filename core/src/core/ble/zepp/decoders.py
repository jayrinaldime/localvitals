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
                if stage_name is not None and sp >= st:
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
    """Decode GDSP 0x4E HRV SDNN (9 B/rec, <IbI> — timestamp precedes tz_q, matching 0x49)."""
    records: list[ZeppHrvSdnnRecord] = []
    for i in range(len(raw) // 9):
        ts, tz_q, sdnn = struct.unpack_from("<IbI", raw, i * 9)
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


# ---------------------------------------------------------------------------
# Milestone 2 High-Resolution, New-Biometric & Auto-Workout Decoders
# ---------------------------------------------------------------------------


class ZeppSecHrSample(_ZeppModel):
    ts_utc: int = Field(ge=0)
    bpm: int = Field(ge=30, le=240)


class ZeppSecHrBlock(_ZeppModel):
    start_ts_utc: int = Field(ge=0)
    sample_count: int = Field(ge=1)
    bpm_bytes: bytes


class ZeppWristTempMinute(_ZeppModel):
    ts_utc: int = Field(ge=0)
    flags: int = Field(ge=0)
    temp_c: float = Field(ge=20.0, le=45.0)


class ZeppRespRateRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    breaths_per_min: float = Field(gt=0.0, le=80.0)
    snr: int | None = None
    channel: int | None = None
    is_event: bool = False


class ZeppOsaSpO2Record(_ZeppModel):
    ts_utc: int = Field(ge=0)
    spo2_pct: int = Field(ge=70, le=100)
    time_flag: int = 0


class ZeppOsaEventRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    spo2_decrease: int = Field(ge=0)


class ZeppOsaResult(_ZeppModel):
    belong_time_utc: int = Field(ge=0)
    odi_valid_time: int = Field(ge=0)
    odi_refined: float = Field(ge=0.0)
    odi_score: int = Field(ge=0, le=255)
    od_num_refined: int = Field(ge=0)


class ZeppRhrRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    rhr_bpm: int = Field(ge=30, le=240)


class ZeppDailyMaxHrRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    max_hr_bpm: int = Field(ge=30, le=240)


class ZeppPaiRecord(_ZeppModel):
    version: int
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    daily_pai: float = Field(ge=0.0)
    total_pai: float = Field(ge=0.0)
    rest_hr: int = Field(ge=0)
    max_hr: int = Field(ge=0)


class ZeppActivityExtMinute(_ZeppModel):
    ts_utc: int = Field(ge=0)
    steps: int = Field(ge=0)
    calories_raw: int = Field(ge=0)
    distance_cm: int = Field(ge=0)
    floors: int = Field(ge=0)


class ZeppAfResultRecord(_ZeppModel):
    """GDSP 0x11 AFib result record.

    Verified enum from decompiled Zepp `AFibData` / `NewAFibData`:
      0 = INSUFFICIENT_DATA, 1 = ATRIAL_FIBRILLATION, 2 = NORMAL,
      3 = BAD_SIGNAL, 8 = UNABLE_JUDGE, 100 = JHM_HIGH_HR, 101 = JHM_LOW_HR.
    """

    ts_utc: int = Field(ge=0)
    result_code: int = Field(ge=0, le=255)

    @property
    def is_afib_positive(self) -> bool:
        return self.result_code == 1


class ZeppRecoveryHrRecord(_ZeppModel):
    ts_utc: int = Field(ge=0)
    samples: list[int]


class ZeppWorkoutSummary(_ZeppModel):
    start_ts_utc: int = Field(ge=0)
    duration_sec: int = Field(ge=0)
    calories_kcal: float | None = None
    distance_m: int | None = None
    avg_speed_kmh: float | None = None
    avg_hr_bpm: int | None = None
    max_hr_bpm: int | None = None
    min_hr_bpm: int | None = None
    aerobic_te: float | None = None
    anaerobic_te: float | None = None
    training_load: int | None = None


class ZeppWorkoutDetail(_ZeppModel):
    start_ts_ms: int | None = None
    hr_samples: list[tuple[int, int]]  # (ts_ms, bpm)


class ZeppSportEffect(_ZeppModel):
    activity_class: int | None = None
    max_hr: int | None = None
    epoc: float | None = None
    vo2max: float | None = None
    aerobic_te: float | None = None
    anaerobic_te: float | None = None
    recovery_min: int | None = None
    weekly_load: int | None = None
    end_ts_utc: int | None = None


class ZeppReadinessScore(_ZeppModel):
    ts_utc: int = Field(ge=0)
    tz_quarter_hours: int
    readiness_score: int = Field(ge=0, le=100)
    physical_score: int | None = None
    mental_score: int | None = None
    sleep_hrv: int | None = None
    sleep_rhr: int | None = None


def decode_iwdc_sport_hr_0x55(raw: bytes) -> list[ZeppSecHrSample]:
    """Decode GDSP 0x55 iwdc_sport_record (5 B/sec: <IB>)."""
    out: list[ZeppSecHrSample] = []
    for i in range(len(raw) // 5):
        ts, bpm = struct.unpack_from("<IB", raw, i * 5)
        if ts > 0 and 30 <= bpm <= 240:
            out.append(ZeppSecHrSample(ts_utc=ts, bpm=bpm))
    return out


def decode_sechrv2_0x57(raw: bytes) -> list[ZeppSecHrBlock]:
    """Decode GDSP 0x57 sechrv2 packed 1 Hz blocks: [start_ts(u32), count(u16), bpm[count]]."""
    blocks: list[ZeppSecHrBlock] = []
    pos = 0
    while pos + 6 <= len(raw):
        start_ts, count = struct.unpack_from("<IH", raw, pos)
        pos += 6
        if count == 0 or pos + count > len(raw):
            break
        blob = raw[pos : pos + count]
        pos += count
        if start_ts > 0:
            blocks.append(ZeppSecHrBlock(start_ts_utc=start_ts, sample_count=count, bpm_bytes=blob))
    return blocks


def decode_wrist_temp_0x2e(raw: bytes, start_ts_utc: int) -> list[ZeppWristTempMinute]:
    """Decode GDSP 0x2E wrist temperature (8 B/min: flags(u16), temp_x100(u16), extra[4])."""
    out: list[ZeppWristTempMinute] = []
    for i in range(len(raw) // 8):
        flags, temp_x100 = struct.unpack_from("<HH", raw, i * 8)
        if temp_x100 == 0 or temp_x100 == 0xFFFF:
            continue
        temp_c = round(temp_x100 / 100.0, 2)
        if 20.0 <= temp_c <= 45.0:
            out.append(
                ZeppWristTempMinute(ts_utc=start_ts_utc + i * 60, flags=flags, temp_c=temp_c)
            )
    return out


def decode_resp_rate_0x38(raw: bytes) -> list[ZeppRespRateRecord]:
    """Decode GDSP 0x38 sleep_respiratory_rate_data (8 B/rec: <IbBBB>)."""
    out: list[ZeppRespRateRecord] = []
    for i in range(len(raw) // 8):
        ts, tz_q, br, snr, chan = struct.unpack_from("<IbBBB", raw, i * 8)
        if ts > 0 and 1 <= br <= 80:
            out.append(
                ZeppRespRateRecord(
                    ts_utc=ts,
                    tz_quarter_hours=tz_q,
                    breaths_per_min=float(br),
                    snr=snr,
                    channel=chan,
                    is_event=False,
                )
            )
    return out


def decode_resp_event_0x39(raw: bytes) -> list[ZeppRespRateRecord]:
    """Decode GDSP 0x39 respiratory rate event (569 B/rec: ts, tz_q, breath_rate, ...)."""
    rec_size = 569
    out: list[ZeppRespRateRecord] = []
    for i in range(len(raw) // rec_size):
        ts, tz_q, br = struct.unpack_from("<IbB", raw, i * rec_size)
        if ts > 0 and 1 <= br <= 80:
            out.append(
                ZeppRespRateRecord(
                    ts_utc=ts,
                    tz_quarter_hours=tz_q,
                    breaths_per_min=float(br),
                    is_event=True,
                )
            )
    return out


def decode_osa_spo2_0x26(raw: bytes) -> list[ZeppOsaSpO2Record]:
    """Decode GDSP 0x26 osa_process_spo2 (v2: 1 B ver + N * 30 B records)."""
    if len(raw) < 31:
        return []
    body = raw[1:]
    out: list[ZeppOsaSpO2Record] = []
    for i in range(len(body) // 30):
        ts, spo2, time_flag = struct.unpack_from("<IBB", body, i * 30)
        if ts > 0 and 70 <= spo2 <= 100:
            out.append(ZeppOsaSpO2Record(ts_utc=ts, spo2_pct=spo2, time_flag=time_flag))
    return out


def decode_osa_event_0x27(raw: bytes) -> list[ZeppOsaEventRecord]:
    """Decode GDSP 0x27 osa_event_information (v2: 1 B ver + N * 485 B records).

    Per Zepp `x480.java`, `decrease` is a signed byte (`DataConstant.INVALID_BYTE = 0x80/-128`).
    Skip invalid/non-positive values so `0x80` is not misreported as a -128% SpO2 drop.
    """
    if len(raw) < 486:
        return []
    body = raw[1:]
    out: list[ZeppOsaEventRecord] = []
    for i in range(len(body) // 485):
        ts, decrease = struct.unpack_from("<Ib", body, i * 485)
        if ts > 0 and decrease > 0:
            out.append(ZeppOsaEventRecord(ts_utc=ts, spo2_decrease=decrease))
    return out


def decode_osa_result_0x4a(raw: bytes) -> list[ZeppOsaResult]:
    """Decode GDSP 0x4A osaresult (2,896 B/rec)."""
    rec_size = 2896
    out: list[ZeppOsaResult] = []
    for i in range(len(raw) // rec_size):
        belong, valid_time, odi_raw, score, _disp, _ver, od_num = struct.unpack_from(
            "<IIIBBBB", raw, i * rec_size
        )
        if belong > 0:
            out.append(
                ZeppOsaResult(
                    belong_time_utc=belong,
                    odi_valid_time=valid_time,
                    odi_refined=round(odi_raw / 100.0, 2) if odi_raw > 100 else float(odi_raw),
                    odi_score=score,
                    od_num_refined=od_num,
                )
            )
    return out


def decode_rhr_0x3a(raw: bytes) -> list[ZeppRhrRecord]:
    """Decode GDSP 0x3A resting_heart_rate (6 B/rec: <IbB>)."""
    out: list[ZeppRhrRecord] = []
    for i in range(len(raw) // 6):
        ts, tz_q, rhr = struct.unpack_from("<IbB", raw, i * 6)
        if ts > 0 and 30 <= rhr <= 240:
            out.append(ZeppRhrRecord(ts_utc=ts, tz_quarter_hours=tz_q, rhr_bpm=rhr))
    return out


def decode_daily_max_hr_0x3d(raw: bytes) -> list[ZeppDailyMaxHrRecord]:
    """Decode GDSP 0x3D daily_maximum_exercise_heart_rate (6 B/rec: <IbB>)."""
    out: list[ZeppDailyMaxHrRecord] = []
    for i in range(len(raw) // 6):
        ts, tz_q, mhr = struct.unpack_from("<IbB", raw, i * 6)
        if ts > 0 and 30 <= mhr <= 240:
            out.append(ZeppDailyMaxHrRecord(ts_utc=ts, tz_quarter_hours=tz_q, max_hr_bpm=mhr))
    return out


def decode_pai_0x0d(raw: bytes) -> list[ZeppPaiRecord]:
    """Decode GDSP 0x0D PAI v5 (102 B/rec)."""
    rec_size = 102
    out: list[ZeppPaiRecord] = []
    for i in range(len(raw) // rec_size):
        off = i * rec_size
        ver, ts, tz_q = struct.unpack_from("<BIi", raw, off)
        daily_pai, total_pai, rest_hr, max_hr = struct.unpack_from("<ffHH", raw, off + 55)
        if ts > 0 and daily_pai >= 0.0 and total_pai >= 0.0:
            out.append(
                ZeppPaiRecord(
                    version=ver,
                    ts_utc=ts,
                    tz_quarter_hours=tz_q,
                    daily_pai=round(float(daily_pai), 2),
                    total_pai=round(float(total_pai), 2),
                    rest_hr=rest_hr,
                    max_hr=max_hr,
                )
            )
    return out


def decode_today_activity_ext_0x58(raw: bytes, start_ts_utc: int) -> list[ZeppActivityExtMinute]:
    """Decode GDSP 0x58 today_activity_extended (12 B/min: <10BH>)."""
    out: list[ZeppActivityExtMinute] = []
    for i in range(len(raw) // 12):
        (
            _ver,
            _dist_type,
            floors,
            _run_d,
            _fat_d,
            _stand_d,
            _walk_d,
            _sit_d,
            steps,
            calu,
            dist_cm,
        ) = struct.unpack_from("<10BH", raw, i * 12)
        out.append(
            ZeppActivityExtMinute(
                ts_utc=start_ts_utc + i * 60,
                steps=steps,
                calories_raw=calu,
                distance_cm=dist_cm,
                floors=floors,
            )
        )
    return out


def decode_af_result_0x11(raw: bytes) -> list[ZeppAfResultRecord]:
    """Decode GDSP 0x11 af_result (5 B/rec: <IB>)."""
    out: list[ZeppAfResultRecord] = []
    for i in range(len(raw) // 5):
        ts, code = struct.unpack_from("<IB", raw, i * 5)
        if ts > 0:
            out.append(ZeppAfResultRecord(ts_utc=ts, result_code=code))
    return out


def decode_recovery_hr_0x46(raw: bytes) -> list[ZeppRecoveryHrRecord]:
    """Decode GDSP 0x46 recovery_heart_rate: [ts(u32), count(u32), samples[count]]."""
    out: list[ZeppRecoveryHrRecord] = []
    pos = 0
    while pos + 8 <= len(raw):
        ts, count = struct.unpack_from("<II", raw, pos)
        pos += 8
        if count == 0 or pos + count > len(raw):
            break
        samples = [b for b in raw[pos : pos + count] if 30 <= b <= 240]
        pos += count
        if ts > 0:
            out.append(ZeppRecoveryHrRecord(ts_utc=ts, samples=samples))
    return out


def _read_varint(buf: bytes, pos: int) -> tuple[int, int]:
    val = 0
    shift = 0
    while pos < len(buf):
        b = buf[pos]
        pos += 1
        val |= (b & 0x7F) << shift
        if not (b & 0x80):
            return val, pos
        shift += 7
        if shift > 63:
            break
    return val, pos


def _parse_proto_fields(buf: bytes) -> dict[int, list[tuple[int, int | bytes]]]:
    """Minimal zero-dependency Protobuf wire decoder (varint, 64-bit, len-delim, 32-bit)."""
    fields: dict[int, list[tuple[int, int | bytes]]] = {}
    pos = 0
    while pos < len(buf):
        tag, pos = _read_varint(buf, pos)
        field_num = tag >> 3
        wire_type = tag & 0x07
        if field_num == 0:
            break
        if wire_type == 0:
            val, pos = _read_varint(buf, pos)
            fields.setdefault(field_num, []).append((0, val))
        elif wire_type == 1:
            if pos + 8 > len(buf):
                break
            fields.setdefault(field_num, []).append((1, buf[pos : pos + 8]))
            pos += 8
        elif wire_type == 2:
            length, pos = _read_varint(buf, pos)
            if pos + length > len(buf):
                break
            fields.setdefault(field_num, []).append((2, buf[pos : pos + length]))
            pos += length
        elif wire_type == 5:
            if pos + 4 > len(buf):
                break
            fields.setdefault(field_num, []).append((5, buf[pos : pos + 4]))
            pos += 4
        else:
            break
    return fields


def _pb_int(fields: dict[int, list[tuple[int, int | bytes]]], num: int) -> int | None:
    vals = fields.get(num)
    if not vals:
        return None
    wt, v = vals[0]
    if wt == 0 and isinstance(v, int):
        return v
    if wt == 5 and isinstance(v, bytes) and len(v) == 4:
        return int(struct.unpack("<f", v)[0])
    return None


def _pb_float(fields: dict[int, list[tuple[int, int | bytes]]], num: int) -> float | None:
    vals = fields.get(num)
    if not vals:
        return None
    wt, v = vals[0]
    if wt == 5 and isinstance(v, bytes) and len(v) == 4:
        return float(struct.unpack("<f", v)[0])
    if wt == 1 and isinstance(v, bytes) and len(v) == 8:
        return float(struct.unpack("<d", v)[0])
    if wt == 0 and isinstance(v, int):
        return float(v)
    return None


def _pb_sub(
    fields: dict[int, list[tuple[int, int | bytes]]], num: int
) -> dict[int, list[tuple[int, int | bytes]]]:
    vals = fields.get(num)
    if not vals:
        return {}
    wt, v = vals[0]
    if wt == 2 and isinstance(v, bytes):
        return _parse_proto_fields(v)
    return {}


def decode_gps_summary_0x05(raw: bytes) -> list[ZeppWorkoutSummary]:
    """Decode GDSP 0x05 gps_summary (optional 2B prefix 0x00 0x80 + Protobuf v2.1)."""
    if len(raw) < 4:
        return []
    body = raw[2:] if raw[:2] == b"\x00\x80" else raw
    root = _parse_proto_fields(body)
    start_ts = _pb_int(_pb_sub(root, 2), 1)
    duration_s = _pb_int(_pb_sub(root, 7), 1) or 0
    if not start_ts or start_ts <= 0:
        return []
    speed_sub = _pb_sub(root, 11)
    avg_speed_ms = _pb_float(speed_sub, 1)
    cal_kcal = _pb_float(_pb_sub(root, 16), 1)
    dist_m = _pb_int(_pb_sub(root, 9), 1)
    hr_sub = _pb_sub(root, 19)
    avg_hr = _pb_int(hr_sub, 1)
    max_hr = _pb_int(hr_sub, 2)
    min_hr = _pb_int(hr_sub, 3)
    te_sub = _pb_sub(root, 21)
    aerobic_te = _pb_float(te_sub, 4)
    anaerobic_te = _pb_float(te_sub, 5)
    load = _pb_int(te_sub, 6)
    return [
        ZeppWorkoutSummary(
            start_ts_utc=start_ts,
            duration_sec=max(0, duration_s),
            calories_kcal=round(cal_kcal, 1) if cal_kcal is not None and cal_kcal >= 0 else None,
            distance_m=dist_m if dist_m is not None and dist_m >= 0 else None,
            avg_speed_kmh=(
                round(avg_speed_ms * 3.6, 2)
                if avg_speed_ms is not None and avg_speed_ms >= 0
                else None
            ),
            avg_hr_bpm=avg_hr if avg_hr is not None and 30 <= avg_hr <= 240 else None,
            max_hr_bpm=max_hr if max_hr is not None and 30 <= max_hr <= 240 else None,
            min_hr_bpm=min_hr if min_hr is not None and 30 <= min_hr <= 240 else None,
            aerobic_te=round(aerobic_te, 2) if aerobic_te is not None else None,
            anaerobic_te=round(anaerobic_te, 2) if anaerobic_te is not None else None,
            training_load=load,
        )
    ]


def decode_gps_detail_0x06(raw: bytes) -> ZeppWorkoutDetail:
    """Decode GDSP 0x06 gps_detail TLV stream (0x01 'psmh'+epoch_ms, 0x08 offset_ms+hr)."""
    pos = 0
    base_ms: int | None = None
    hr_samples: list[tuple[int, int]] = []
    while pos + 2 <= len(raw):
        tag = raw[pos]
        length = raw[pos + 1]
        pos += 2
        if pos + length > len(raw):
            break
        val = raw[pos : pos + length]
        pos += length
        if tag == 0x01 and length >= 12 and val[:4] == b"psmh":
            (base_ms,) = struct.unpack_from("<Q", val, 4)
        elif tag == 0x08 and length >= 3 and base_ms is not None:
            offset_ms, bpm = struct.unpack_from("<HB", val, 0)
            if 30 <= bpm <= 240:
                hr_samples.append((base_ms + offset_ms, bpm))
    return ZeppWorkoutDetail(start_ts_ms=base_ms, hr_samples=hr_samples)


def decode_sports_effect_0x3b(raw: bytes) -> ZeppSportEffect | None:
    """Decode GDSP 0x3B SportEffectMessage Protobuf."""
    if not raw:
        return None
    root = _parse_proto_fields(raw)
    if not root:
        return None
    return ZeppSportEffect(
        activity_class=_pb_int(root, 3),
        max_hr=_pb_int(root, 4),
        epoc=_pb_float(root, 6),
        vo2max=_pb_float(root, 7),
        aerobic_te=_pb_float(root, 8),
        anaerobic_te=_pb_float(root, 9),
        recovery_min=_pb_int(root, 11),
        weekly_load=_pb_int(root, 15),
        end_ts_utc=_pb_int(root, 26),
    )


def decode_readiness_score_mod73(resp: bytes) -> list[ZeppReadinessScore]:
    """Decode ReadinessModule (Mod 73) 0x08 ReadinessScore response (41 B/rec)."""
    if len(resp) < 43 or resp[0] != 0x09:
        return []
    # Header: [0x09, status(0x01), ...] or [0x09, count, ...]
    body = resp[2:]
    if len(body) % 41 != 0 and len(resp) >= 44 and (len(resp) - 3) % 41 == 0:
        body = resp[3:]
    rec_size = 41
    out: list[ZeppReadinessScore] = []
    for i in range(len(body) // rec_size):
        off = i * rec_size
        ts, _ts_upd, tz_q, _status, sleep_hrv, sleep_rhr = struct.unpack_from("<IIbBBB", body, off)
        # rdns_score, phy_score, ment_score follow insight_id(u16) + alg_ver(u8) + alg_sub(u8)
        rdns_score, phy_score, ment_score = struct.unpack_from("<BBB", body, off + 16)
        if ts > 0 and 0 <= rdns_score <= 100:
            out.append(
                ZeppReadinessScore(
                    ts_utc=ts,
                    tz_quarter_hours=tz_q,
                    readiness_score=rdns_score,
                    physical_score=phy_score if phy_score <= 100 else None,
                    mental_score=ment_score if ment_score <= 100 else None,
                    sleep_hrv=sleep_hrv if sleep_hrv > 0 else None,
                    sleep_rhr=sleep_rhr if 30 <= sleep_rhr <= 240 else None,
                )
            )
    return out

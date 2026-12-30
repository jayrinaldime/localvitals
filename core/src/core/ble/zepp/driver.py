"""ZeppHelioStrapDriver: WearableDriverPort implementation & canonical rollup ingestion."""

from __future__ import annotations

import contextlib
import datetime
import hashlib
import json
import logging
import time
from collections import defaultdict
from collections.abc import Callable
from typing import Any

from bleak import BleakClient
from sqlalchemy import select

from core.analytics.alerts import evaluate_low_battery
from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.discovery import PresenceResult, discover_watch, resolve_ble_adapter
from core.ble.discovery import scan_presence as core_scan_presence
from core.ble.secret_store import DeviceSecretStore
from core.ble.zepp.channel_v2 import ChannelV2Client, ZeppGattTransportProtocol, ZeppProtocolError
from core.ble.zepp.constants import (
    CHAR_DIS_FIRMWARE,
    CHAR_DIS_HARDWARE,
    CHAR_HUAMI_BATTERY,
    CHAR_STD_BATTERY,
    DEFAULT_ZEPP_ADVERTISED_NAMES,
    DRIVER_ID_ZEPP_HELIO_STRAP,
    GDSP_STREAM_ACTIVITY,
    GDSP_STREAM_AF_RESULT,
    GDSP_STREAM_ALLDAY_STRESS,
    GDSP_STREAM_DAILY_MAX_HR,
    GDSP_STREAM_GPS_DETAIL,
    GDSP_STREAM_GPS_SUMMARY,
    GDSP_STREAM_HRV,
    GDSP_STREAM_HRV_SDNN,
    GDSP_STREAM_IWDC_SPORT_HR,
    GDSP_STREAM_OSA_EVENT,
    GDSP_STREAM_OSA_RESULT,
    GDSP_STREAM_OSA_SPO2,
    GDSP_STREAM_PAI,
    GDSP_STREAM_RECOVERY_HR,
    GDSP_STREAM_RESP_EVENT,
    GDSP_STREAM_RESP_RATE,
    GDSP_STREAM_RHR,
    GDSP_STREAM_SECHRV2,
    GDSP_STREAM_SLEEP_RESULT,
    GDSP_STREAM_SPO2,
    GDSP_STREAM_SPORTS_EFFECT,
    GDSP_STREAM_WRIST_TEMP,
    HEALTH_FID_ALLDAY_SPO2,
    HEALTH_FID_ALLDAY_STRESS,
    HEALTH_FID_EXTERNAL_HR_BROADCAST,
    HEALTH_FID_HR_FREQ,
    HEALTH_FID_SCIENTIFIC_SLEEP,
    HEALTH_FID_SLEEP_SPO2_OSA,
    HELIO_STRAP_CONFIG_SCHEMA,
    MOD_REALTIME_ACTIVITY,
    SETTINGS_FTYPE_BOOL,
    SETTINGS_FTYPE_ENUM,
    ZEPP_SECRET_PREFIX,
)
from core.ble.zepp.controls import (
    ZeppAlarmRecord,
    add_alarms,
    delete_alarms,
    list_alarms,
    modify_alarms,
    read_health_settings,
    read_readiness_scores,
    trigger_vibrate,
    write_current_time,
    write_health_settings,
    write_user_biometrics,
)
from core.ble.zepp.decoders import (
    ZeppActivityMinute,
    ZeppAfResultRecord,
    ZeppBatteryInfo,
    ZeppHrvRmssdRecord,
    ZeppHrvSdnnRecord,
    ZeppOsaSpO2Record,
    ZeppRealtimeActivity,
    ZeppRecoveryHrRecord,
    ZeppRespRateRecord,
    ZeppSecHrBlock,
    ZeppSecHrSample,
    ZeppSleepResult,
    ZeppSpO2Record,
    ZeppSportEffect,
    ZeppStressMinute,
    ZeppWorkoutDetail,
    ZeppWorkoutSummary,
    ZeppWristTempMinute,
    decode_activity_0x01,
    decode_af_result_0x11,
    decode_daily_max_hr_0x3d,
    decode_gps_detail_0x06,
    decode_gps_summary_0x05,
    decode_hrv_0x49,
    decode_hrv_sdnn_0x4e,
    decode_huami_battery_00000006,
    decode_iwdc_sport_hr_0x55,
    decode_osa_event_0x27,
    decode_osa_result_0x4a,
    decode_osa_spo2_0x26,
    decode_pai_0x0d,
    decode_realtime_activity_mod22,
    decode_recovery_hr_0x46,
    decode_resp_event_0x39,
    decode_resp_rate_0x38,
    decode_rhr_0x3a,
    decode_sechrv2_0x57,
    decode_sleep_0x48,
    decode_spo2_0x25,
    decode_sports_effect_0x3b,
    decode_std_battery_0x2a19,
    decode_stress_0x13,
    decode_wrist_temp_0x2e,
)
from core.ble.zepp.gdsp import GdspClient, GdspSegment
from core.db.models import BodyWeightLog
from core.db.repository import WatchRepository, compute_profile_sync_hash
from core.schemas import (
    Activity1mDTO,
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    DailyReadinessMetricDTO,
    DeviceAlarmDTO,
    DeviceAlertDTO,
    DeviceInfoDTO,
    HeartRate1mDTO,
    HeartRate1sBlockDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    SkinTemperature1mDTO,
    SleepRespiratoryRateDTO,
    SleepSegmentDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
    SpO2ReadingDTO,
    Stress1mDTO,
    Stress30mDTO,
    WriteStats,
)
from core.sync.engine import ALL_SYNC_DOMAINS, SyncResult
from core.sync.timestamps import current_local_context

LOGGER = logging.getLogger(__name__)

DEFAULT_ZEPP_LOOKBACK_DAYS = 7

# Mapping between canonical LocalVitals desired_device_configs keys and Mod 10 HEALTH fields
_CONFIG_KEY_TO_HEALTH_FIELD: dict[str, tuple[int, int]] = {
    "hr_continuous": (HEALTH_FID_HR_FREQ, SETTINGS_FTYPE_ENUM),
    "spo2_auto": (HEALTH_FID_ALLDAY_SPO2, SETTINGS_FTYPE_BOOL),
    "stress_auto": (HEALTH_FID_ALLDAY_STRESS, SETTINGS_FTYPE_BOOL),
    "scientific_sleep": (HEALTH_FID_SCIENTIFIC_SLEEP, SETTINGS_FTYPE_BOOL),
    "sleep_spo2_osa": (HEALTH_FID_SLEEP_SPO2_OSA, SETTINGS_FTYPE_BOOL),
    "external_hr_broadcast": (HEALTH_FID_EXTERNAL_HR_BROADCAST, SETTINGS_FTYPE_BOOL),
}


def _local_date_and_minute(ts_utc: int, tz_offset_min: int) -> tuple[str, int, int]:
    """Convert UTC epoch seconds to (YYYY-MM-DD, minute_of_day, midnight_ts_utc)."""
    tz = datetime.timezone(datetime.timedelta(minutes=tz_offset_min))
    dt = datetime.datetime.fromtimestamp(ts_utc, tz=tz)
    midnight = dt.replace(hour=0, minute=0, second=0, microsecond=0)
    minute_of_day = dt.hour * 60 + dt.minute
    return dt.date().isoformat(), minute_of_day, int(midnight.timestamp())


def rollup_activity_0x01_to_hr_5m(
    records: list[ZeppActivityMinute],
    device_mac: str,
    tz_offset_min: int,
) -> list[HeartRate5mDTO]:
    """Roll up 1-minute GDSP 0x01 heart rate samples into canonical 5-minute mean BPM buckets."""
    buckets: dict[tuple[str, int], tuple[int, list[int]]] = {}
    for rec in records:
        if rec.hr_bpm is None:
            continue
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        slot = minute_of_day // 5
        key = (local_date, slot)
        if key not in buckets:
            buckets[key] = (midnight_ts + slot * 300, [])
        buckets[key][1].append(rec.hr_bpm)

    dtos: list[HeartRate5mDTO] = []
    for (local_date, slot), (bucket_ts, values) in sorted(buckets.items()):
        mean_bpm = round(sum(values) / len(values))
        if 30 <= mean_bpm <= 240:
            dtos.append(
                HeartRate5mDTO(
                    device_mac=device_mac,
                    local_date=local_date,
                    slot_index=slot,
                    bucket_ts_utc=bucket_ts,
                    tz_offset_min=tz_offset_min,
                    bpm=mean_bpm,
                )
            )
    return dtos


def rollup_activity_0x01_to_activity_15m(
    records: list[ZeppActivityMinute],
    device_mac: str,
    tz_offset_min: int,
    daily_totals: dict[str, ZeppRealtimeActivity] | None = None,
) -> list[Activity15mDTO]:
    """Roll up 1-min GDSP 0x01 steps into 15-min buckets, scaling kcal/distance from Mod 22."""
    buckets: dict[tuple[str, int], tuple[int, int]] = {}
    day_step_sums: dict[str, int] = defaultdict(int)

    for rec in records:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        slot = minute_of_day // 15
        key = (local_date, slot)
        prev_ts, prev_steps = buckets.get(key, (midnight_ts + slot * 900, 0))
        buckets[key] = (prev_ts, prev_steps + rec.steps)
        day_step_sums[local_date] += rec.steps

    totals = daily_totals or {}
    dtos: list[Activity15mDTO] = []
    for (local_date, slot), (bucket_ts, steps) in sorted(buckets.items()):
        cal = 0
        dist_m = 0
        day_tot = totals.get(local_date)
        total_steps_for_day = day_step_sums.get(local_date, 0)
        if day_tot is not None and total_steps_for_day > 0 and steps > 0:
            ratio = steps / total_steps_for_day
            cal = round(day_tot.calories_kcal * ratio)
            dist_m = round(day_tot.distance_m * ratio)
        dtos.append(
            Activity15mDTO(
                device_mac=device_mac,
                local_date=local_date,
                slot_index=slot,
                bucket_ts_utc=bucket_ts,
                tz_offset_min=tz_offset_min,
                steps=steps,
                calories=cal,
                distance_m=dist_m,
            )
        )
    return dtos


def rollup_spo2_0x25_to_hourly(
    records: list[ZeppSpO2Record],
    device_mac: str,
    tz_offset_min: int,
) -> list[SpO2HourlyDTO]:
    """Roll up GDSP 0x25 SpO2 readings into canonical hourly min/max buckets."""
    buckets: dict[tuple[str, int], tuple[int, list[int]]] = {}
    for rec in records:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        hour = minute_of_day // 60
        key = (local_date, hour)
        if key not in buckets:
            buckets[key] = (midnight_ts + hour * 3600, [])
        buckets[key][1].append(rec.spo2_pct)

    dtos: list[SpO2HourlyDTO] = []
    for (local_date, hour), (bucket_ts, values) in sorted(buckets.items()):
        dtos.append(
            SpO2HourlyDTO(
                device_mac=device_mac,
                local_date=local_date,
                hour_index=hour,
                bucket_ts_utc=bucket_ts,
                tz_offset_min=tz_offset_min,
                min_spo2=min(values),
                max_spo2=max(values),
            )
        )
    return dtos


def rollup_stress_0x13_to_30m(
    records: list[ZeppStressMinute],
    device_mac: str,
    tz_offset_min: int,
) -> list[Stress30mDTO]:
    """Roll up 1-minute GDSP 0x13 stress readings into canonical 30-minute mean buckets."""
    buckets: dict[tuple[str, int], tuple[int, list[int]]] = {}
    for rec in records:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        slot = minute_of_day // 30
        key = (local_date, slot)
        if key not in buckets:
            buckets[key] = (midnight_ts + slot * 1800, [])
        buckets[key][1].append(rec.stress_value)

    dtos: list[Stress30mDTO] = []
    for (local_date, slot), (bucket_ts, values) in sorted(buckets.items()):
        mean_val = max(1, min(100, round(sum(values) / len(values))))
        dtos.append(
            Stress30mDTO(
                device_mac=device_mac,
                local_date=local_date,
                slot_index=slot,
                bucket_ts_utc=bucket_ts,
                tz_offset_min=tz_offset_min,
                stress_value=mean_val,
            )
        )
    return dtos


def rollup_hrv_0x49_to_30m(
    records: list[ZeppHrvRmssdRecord],
    device_mac: str,
    tz_offset_min: int,
) -> list[HRV30mDTO]:
    """Roll up GDSP 0x49 HRV RMSSD readings into canonical 30-minute mean buckets."""
    buckets: dict[tuple[str, int], tuple[int, list[int]]] = {}
    for rec in records:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        slot = minute_of_day // 30
        key = (local_date, slot)
        if key not in buckets:
            buckets[key] = (midnight_ts + slot * 1800, [])
        buckets[key][1].append(rec.rmssd_ms)

    dtos: list[HRV30mDTO] = []
    for (local_date, slot), (bucket_ts, values) in sorted(buckets.items()):
        mean_val = max(1, min(255, round(sum(values) / len(values))))
        dtos.append(
            HRV30mDTO(
                device_mac=device_mac,
                local_date=local_date,
                slot_index=slot,
                bucket_ts_utc=bucket_ts,
                tz_offset_min=tz_offset_min,
                hrv_ms=mean_val,
            )
        )
    return dtos


def _wear_state_from_base_mode(base_mode: int) -> str:
    if base_mode == 3:
        return "nonwear"
    if base_mode == 6:
        return "charging"
    if base_mode in {4, 5, 7, 8}:
        return "sleep"
    return "worn"


def convert_activity_0x01_to_1m_dtos(
    records: list[ZeppActivityMinute],
    device_mac: str,
    tz_offset_min: int,
) -> tuple[list[HeartRate1mDTO], list[Activity1mDTO]]:
    """Convert 1-minute GDSP 0x01 records into HeartRate1mDTOs and Activity1mDTOs."""
    hr_dtos: list[HeartRate1mDTO] = []
    act_dtos: list[Activity1mDTO] = []
    for rec in records:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(rec.ts_utc, tz_offset_min)
        bucket_ts = midnight_ts + minute_of_day * 60
        act_dtos.append(
            Activity1mDTO(
                device_mac=device_mac,
                local_date=local_date,
                minute_index=minute_of_day,
                bucket_ts_utc=bucket_ts,
                tz_offset_min=tz_offset_min,
                steps=rec.steps,
                intensity=rec.intensity,
                category_raw=rec.category,
                wear_state=_wear_state_from_base_mode(rec.base_mode),  # type: ignore[arg-type]
            )
        )
        if rec.hr_bpm is not None:
            hr_dtos.append(
                HeartRate1mDTO(
                    device_mac=device_mac,
                    local_date=local_date,
                    minute_index=minute_of_day,
                    bucket_ts_utc=bucket_ts,
                    tz_offset_min=tz_offset_min,
                    avg_bpm=rec.hr_bpm,
                    min_bpm=rec.hr_bpm,
                    max_bpm=rec.hr_bpm,
                    sample_count=1,
                )
            )
    return hr_dtos, act_dtos


def convert_sechrv2_to_1s_and_1m(
    blocks: list[ZeppSecHrBlock],
    sport_samples: list[ZeppSecHrSample],
    device_mac: str,
    tz_offset_min: int,
) -> tuple[list[HeartRate1sBlockDTO], list[HeartRate1mDTO]]:
    """Convert 0x57 1 Hz blocks (+ 0x55 sport HR) into HeartRate1sBlockDTOs and 1-min rollups."""
    block_dtos: list[HeartRate1sBlockDTO] = []
    per_min: dict[tuple[str, int], tuple[int, list[int]]] = {}

    for blk in blocks:
        local_date, minute_of_day, midnight_ts = _local_date_and_minute(
            blk.start_ts_utc, tz_offset_min
        )
        slot = minute_of_day // 5
        blob = blk.bpm_bytes[:300]
        if blob:
            block_dtos.append(
                HeartRate1sBlockDTO(
                    device_mac=device_mac,
                    local_date=local_date,
                    slot_index=slot,
                    start_ts_utc=blk.start_ts_utc,
                    tz_offset_min=tz_offset_min,
                    sample_count=len(blob),
                    bpm_blob=blob,
                )
            )
        for offset_sec, bpm in enumerate(blob):
            if 30 <= bpm <= 240:
                ld, m_idx, mid = _local_date_and_minute(
                    blk.start_ts_utc + offset_sec, tz_offset_min
                )
                key = (ld, m_idx)
                if key not in per_min:
                    per_min[key] = (mid + m_idx * 60, [])
                per_min[key][1].append(bpm)

    for sample in sport_samples:
        ld, m_idx, mid = _local_date_and_minute(sample.ts_utc, tz_offset_min)
        key = (ld, m_idx)
        if key not in per_min:
            per_min[key] = (mid + m_idx * 60, [])
        per_min[key][1].append(sample.bpm)

    hr1m_dtos: list[HeartRate1mDTO] = []
    for (ld, m_idx), (bucket_ts, vals) in sorted(per_min.items()):
        avg_v = round(sum(vals) / len(vals))
        min_v = min(vals)
        max_v = max(vals)
        if 30 <= avg_v <= 240:
            hr1m_dtos.append(
                HeartRate1mDTO(
                    device_mac=device_mac,
                    local_date=ld,
                    minute_index=m_idx,
                    bucket_ts_utc=bucket_ts,
                    tz_offset_min=tz_offset_min,
                    avg_bpm=avg_v,
                    min_bpm=min_v,
                    max_bpm=max_v,
                    sample_count=len(vals),
                )
            )
    return block_dtos, hr1m_dtos


def convert_sleep_0x48_to_sessions(
    records: list[ZeppSleepResult],
    device_mac: str,
    tz_offset_min: int,
) -> list[SleepSessionDTO]:
    """Convert decoded GDSP 0x48 daily sleep results into canonical SleepSessionDTOs."""
    sessions: list[SleepSessionDTO] = []
    for rec in records:
        local_date, _, _ = _local_date_and_minute(rec.belong_time_utc, tz_offset_min)

        if rec.has_main_sleep and rec.main_end_min > rec.main_start_min:
            # Real Zepp/Helio Strap 0x48 firmware encodes main/stage minute offsets relative
            # to (belong_time_utc - 86400) so pre-midnight (<1440) and post-midnight (>=1440)
            # minutes are both positive, and uses inclusive [start, stop] minute indices.
            uses_prev_day_base = rec.main_end_min >= 1440 or (
                rec.ts_utc > 0 and rec.belong_time_utc + rec.main_end_min * 60 > rec.ts_utc + 43200
            )
            base_ts = rec.belong_time_utc - 86400 if uses_prev_day_base else rec.belong_time_utc
            start_ts = base_ts + rec.main_start_min * 60
            end_ts = base_ts + rec.main_end_min * 60
            segs: list[SleepSegmentDTO] = []
            for idx, st in enumerate(rec.main_stages):
                inclusive = uses_prev_day_base or st.stop_offset_min == st.start_offset_min
                dur = (
                    st.stop_offset_min - st.start_offset_min + 1
                    if inclusive
                    else max(1, st.stop_offset_min - st.start_offset_min)
                )
                segs.append(
                    SleepSegmentDTO(
                        seq_index=idx,
                        stage=st.stage,
                        raw_stage_code=st.raw_mode,
                        start_ts_utc=base_ts + st.start_offset_min * 60,
                        duration_min=dur,
                    )
                )
            seg_sig = json.dumps(
                [(s.stage, s.start_ts_utc, s.duration_min) for s in segs], separators=(",", ":")
            )
            seg_hash = hashlib.sha256(seg_sig.encode("utf-8")).hexdigest()
            total_min = rec.deep_min + rec.light_min + rec.rem_min + rec.wake_min
            if total_min == 0:
                total_min = max(0, rec.main_end_min - rec.main_start_min)
            sessions.append(
                SleepSessionDTO(
                    device_mac=device_mac,
                    local_date=local_date,
                    is_nap=False,
                    start_ts_utc=start_ts,
                    end_ts_utc=end_ts,
                    tz_offset_min=tz_offset_min,
                    total_min=total_min,
                    deep_min=rec.deep_min,
                    light_min=rec.light_min,
                    rem_min=rec.rem_min,
                    awake_min=rec.wake_min,
                    protocol_version="zepp_gdsp_0x48",
                    segments_sha256=seg_hash,
                    segments=segs,
                )
            )

        for nap in rec.short_sleeps:
            if nap.stop_offset_min <= nap.start_offset_min or nap.duration_min <= 0:
                continue
            nap_base = rec.belong_time_utc - 86400 if nap.stop_offset_min >= 1440 else rec.belong_time_utc
            nap_start = nap_base + nap.start_offset_min * 60
            nap_end = nap_base + nap.stop_offset_min * 60
            nap_segs = [
                SleepSegmentDTO(
                    seq_index=0,
                    stage="nap",
                    raw_stage_code=4,
                    start_ts_utc=nap_start,
                    duration_min=nap.duration_min,
                )
            ]
            seg_hash = hashlib.sha256(f"nap:{nap_start}:{nap.duration_min}".encode()).hexdigest()
            sessions.append(
                SleepSessionDTO(
                    device_mac=device_mac,
                    local_date=local_date,
                    is_nap=True,
                    start_ts_utc=nap_start,
                    end_ts_utc=nap_end,
                    tz_offset_min=tz_offset_min,
                    total_min=nap.duration_min,
                    deep_min=0,
                    light_min=nap.duration_min,
                    rem_min=0,
                    awake_min=0,
                    protocol_version="zepp_gdsp_0x48",
                    segments_sha256=seg_hash,
                    segments=nap_segs,
                )
            )
    return sessions


class BleakZeppTransport:
    """Live Bleak GATT transport adapter implementing ZeppGattTransportProtocol."""

    def __init__(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        adapter: str | None = None,
        scan_timeout: float = 25.0,
    ) -> None:
        self._device_mac = device_mac
        self._device_name = device_name or DEFAULT_ZEPP_ADVERTISED_NAMES[0]
        self._os_address = os_address
        self._cached_address = cached_address
        self._adapter = adapter
        self._scan_timeout = scan_timeout
        self._client: BleakClient | None = None
        self._resolved_address: str = os_address or cached_address or device_mac

    @property
    def address(self) -> str:
        return self._resolved_address

    @property
    def device_name(self) -> str:
        return self._device_name

    @property
    def mtu(self) -> int:
        if self._client is not None:
            raw_mtu = getattr(self._client, "mtu_size", 247)
            return max(20, int(raw_mtu) - 3)
        return 244

    async def connect(self) -> None:
        target: Any = self._os_address or self._cached_address
        if target is None:
            dev = await discover_watch(
                target_name=self._device_name,
                target_mac=self._device_mac,
                scan_timeout=self._scan_timeout,
                adapter=self._adapter,
            )
            if dev is None:
                raise RuntimeError(
                    f"Amazfit Helio Strap {self._device_name} ({self._device_mac}) not found"
                )
            target = dev
            self._resolved_address = dev.address
            if dev.name:
                self._device_name = dev.name
        else:
            self._resolved_address = str(target)

        resolved_adapter = await resolve_ble_adapter(self._adapter)
        kwargs: dict[str, Any] = {"timeout": 20.0}
        if resolved_adapter is not None:
            kwargs["adapter"] = resolved_adapter
        self._client = BleakClient(target, **kwargs)
        await self._client.connect()

    async def disconnect(self) -> None:
        if self._client is not None:
            with contextlib.suppress(Exception):
                await self._client.disconnect()
            self._client = None

    async def __aenter__(self) -> BleakZeppTransport:
        await self.connect()
        return self

    async def __aexit__(self, *_: object) -> None:
        await self.disconnect()

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None:
        assert self._client is not None

        def _wrap(_sender: Any, data: bytearray) -> None:
            callback(bytes(data))

        await self._client.start_notify(char_uuid, _wrap)

    async def stop_notify(self, char_uuid: str) -> None:
        if self._client is not None:
            with contextlib.suppress(Exception):
                await self._client.stop_notify(char_uuid)

    async def write_gatt_char(self, char_uuid: str, data: bytes, *, response: bool = False) -> None:
        assert self._client is not None
        await self._client.write_gatt_char(char_uuid, data, response=response)

    async def read_gatt_char(self, char_uuid: str) -> bytes:
        assert self._client is not None
        return bytes(await self._client.read_gatt_char(char_uuid))


class ZeppHelioStrapDriver:
    """WearableDriverPort implementation for the Amazfit Helio Strap (stuttgartw)."""

    def __init__(self) -> None:
        self._last_seen_addresses: dict[str, str] = {}

    @property
    def driver_id(self) -> str:
        return DRIVER_ID_ZEPP_HELIO_STRAP

    def config_schema(self) -> dict[str, Any]:
        return dict(HELIO_STRAP_CONFIG_SCHEMA)

    @staticmethod
    def _require_auth_key(device_mac: str, secret_store: DeviceSecretStore | None) -> bytes:
        if secret_store is None:
            raise ZeppProtocolError(
                f"DeviceSecretStore is required to load authKey for Helio Strap {device_mac}"
            )
        key = secret_store.load_key(device_mac, prefix=ZEPP_SECRET_PREFIX)
        if key is None:
            key_path = secret_store.key_path(device_mac, prefix=ZEPP_SECRET_PREFIX)
            raise ZeppProtocolError(f"No 16-byte authKey found in {key_path}")
        return key

    async def scan_presence(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        scan_timeout: float = 18.0,
        adapter: str | None = None,
    ) -> PresenceResult:
        result = await core_scan_presence(
            target_name=device_name or DEFAULT_ZEPP_ADVERTISED_NAMES[0],
            target_mac=device_mac,
            scan_timeout=scan_timeout,
            adapter=adapter,
        )
        if result.address:
            self._last_seen_addresses[device_mac] = result.address
        return result

    async def sync(
        self,
        repo: WatchRepository,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        lookback_days: int | None = None,
        domains: tuple[str, ...] | None = None,
        sync_clock: bool = True,
        secret_store: DeviceSecretStore | None = None,
    ) -> SyncResult:
        auth_key = self._require_auth_key(device_mac, secret_store)
        resolved_cached = cached_address or self._last_seen_addresses.get(device_mac)
        async with BleakZeppTransport(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=resolved_cached,
            adapter=adapter,
            scan_timeout=connect_timeout,
        ) as transport:
            self._last_seen_addresses[device_mac] = transport.address
            return await self.sync_with_transport(
                repo,
                transport,
                device_mac=device_mac,
                auth_key=auth_key,
                user_id=user_id,
                assignment_id=assignment_id,
                lookback_days=lookback_days,
                domains=domains,
                sync_clock=sync_clock,
            )

    @staticmethod
    def _resolve_owner(
        repo: WatchRepository,
        device_mac: str,
        user_id: int | None,
        assignment_id: int | None,
    ) -> tuple[int, int | None]:
        if user_id is not None:
            if assignment_id is not None:
                return user_id, assignment_id
            active = repo.get_active_assignment(device_mac)
            aid = active.assignment_id if (active and active.user_id == user_id) else None
            return user_id, aid
        active = repo.get_active_assignment(device_mac)
        if active is not None:
            return active.user_id, active.assignment_id
        default_user = repo.get_default_user()
        if default_user is not None:
            return default_user.user_id, None
        raise ValueError(f"Helio Strap {device_mac} has no active user assignment or default user.")

    async def sync_with_transport(
        self,
        repo: WatchRepository,
        transport: ZeppGattTransportProtocol,
        *,
        device_mac: str,
        auth_key: bytes,
        user_id: int | None = None,
        assignment_id: int | None = None,
        lookback_days: int | None = None,
        domains: tuple[str, ...] | None = None,
        sync_clock: bool = True,
        compute_energy: bool = True,
        now_local: datetime.datetime | None = None,
        client_priv_24: bytes | None = None,
    ) -> SyncResult:
        """Full authenticated sync over any ZeppGattTransportProtocol (Bleak or Virtual Twin)."""
        anchor_date, tz_offset_min, _ = current_local_context(now_local)
        tz_q = tz_offset_min // 15
        now_utc = int(now_local.timestamp()) if now_local is not None else int(time.time())
        eff_lookback = lookback_days if lookback_days is not None else DEFAULT_ZEPP_LOOKBACK_DAYS
        default_since = now_utc - eff_lookback * 86400

        owner_user_id, owner_assignment_id = self._resolve_owner(
            repo, device_mac, user_id, assignment_id
        )

        chv2 = ChannelV2Client(transport)
        gdsp = GdspClient(chv2)
        await chv2.start()
        try:
            await chv2.authenticate(auth_key, client_priv_24=client_priv_24)
            await chv2.discover_encrypted_modules()

            # Read Device Information Service revisions if available
            fw_rev: str | None = None
            hw_rev: str | None = None
            with contextlib.suppress(Exception):
                fw_rev = (await transport.read_gatt_char(CHAR_DIS_FIRMWARE)).decode(
                    "utf-8", errors="ignore"
                ).strip("\x00 ") or None
            with contextlib.suppress(Exception):
                hw_rev = (await transport.read_gatt_char(CHAR_DIS_HARDWARE)).decode(
                    "utf-8", errors="ignore"
                ).strip("\x00 ") or None

            repo.upsert_device(
                DeviceInfoDTO(
                    device_mac=device_mac,
                    name=transport.device_name,
                    os_ble_address=transport.address,
                    firmware_rev=fw_rev,
                    hardware_rev=hw_rev,
                ),
                now_utc=now_utc,
            )
            repo.set_device_driver_and_interval(
                device_mac,
                driver_id=DRIVER_ID_ZEPP_HELIO_STRAP,
                config_schema_json=json.dumps(self.config_schema(), sort_keys=True),
                now_utc=now_utc,
            )

            if sync_clock:
                with contextlib.suppress(Exception):
                    await write_current_time(chv2, dt=now_local)

            run_id = repo.start_sync_run(
                device_mac=device_mac,
                tz_offset_min=tz_offset_min,
                lookback_days=eff_lookback,
                user_id=owner_user_id,
                assignment_id=owner_assignment_id,
            )
            result = SyncResult(run_id=run_id, device_mac=device_mac, status="running")
            requested = list(dict.fromkeys(domains if domains is not None else ALL_SYNC_DOMAINS))
            touched_dates: set[str] = {anchor_date.isoformat()}

            cursors = repo.get_device_gdsp_cursors(device_mac)
            daily_totals_map: dict[str, ZeppRealtimeActivity] = {}
            activity_records_cache: list[ZeppActivityMinute] | None = None

            await gdsp.start()
            try:
                for domain in requested:
                    try:
                        if domain == "battery":
                            stats, alerts = await self._sync_battery(
                                repo, transport, device_mac, run_id, now_utc
                            )
                            result.domain_stats.append(stats)
                            result.alerts.extend(alerts)
                        elif domain == "configs":
                            stats = await self._sync_configs(
                                repo, chv2, device_mac, run_id, now_utc
                            )
                            result.domain_stats.append(stats)
                        elif domain == "daily_summary":
                            stats, rt = await self._sync_daily_summary(
                                repo, chv2, device_mac, owner_user_id, run_id, anchor_date, now_utc
                            )
                            if rt is not None:
                                daily_totals_map[anchor_date.isoformat()] = rt
                            result.domain_stats.append(stats)
                        elif domain in {"hr_5m", "activity_15m"}:
                            if activity_records_cache is None:
                                activity_records_cache = await self._fetch_activity_0x01(
                                    gdsp, cursors, default_since, tz_q
                                )
                            if domain == "hr_5m":
                                hr_dtos = rollup_activity_0x01_to_hr_5m(
                                    activity_records_cache, device_mac, tz_offset_min
                                )
                                stats = repo.upsert_heart_rate_5m(
                                    hr_dtos,
                                    fetched_raw=len(activity_records_cache),
                                    skipped_invalid=0,
                                    user_id=owner_user_id,
                                    run_id=run_id,
                                )
                                touched_dates.update(d.local_date for d in hr_dtos)
                                result.domain_stats.append(stats)
                                # Also persist 1-min HR & 1 Hz blocks (0x57 / 0x55)
                                hr1m_from_01, _ = convert_activity_0x01_to_1m_dtos(
                                    activity_records_cache, device_mac, tz_offset_min
                                )
                                if hr1m_from_01:
                                    repo.upsert_heart_rate_1m(
                                        hr1m_from_01,
                                        fetched_raw=len(hr1m_from_01),
                                        skipped_invalid=0,
                                        user_id=owner_user_id,
                                        run_id=run_id,
                                    )
                                with contextlib.suppress(Exception):
                                    sec_dates = await self._sync_hr_1s_and_sport(
                                        repo,
                                        gdsp,
                                        cursors,
                                        default_since,
                                        tz_q,
                                        tz_offset_min,
                                        device_mac,
                                        owner_user_id,
                                        run_id,
                                    )
                                    touched_dates.update(sec_dates)
                            else:
                                act_dtos = rollup_activity_0x01_to_activity_15m(
                                    activity_records_cache,
                                    device_mac,
                                    tz_offset_min,
                                    daily_totals=daily_totals_map,
                                )
                                stats = repo.upsert_activity_15m(
                                    act_dtos,
                                    fetched_raw=len(activity_records_cache),
                                    skipped_invalid=0,
                                    user_id=owner_user_id,
                                    run_id=run_id,
                                )
                                touched_dates.update(d.local_date for d in act_dtos)
                                result.domain_stats.append(stats)
                                _, act1m_dtos = convert_activity_0x01_to_1m_dtos(
                                    activity_records_cache, device_mac, tz_offset_min
                                )
                                if act1m_dtos:
                                    repo.upsert_activity_1m(
                                        act1m_dtos,
                                        fetched_raw=len(act1m_dtos),
                                        skipped_invalid=0,
                                        user_id=owner_user_id,
                                        run_id=run_id,
                                    )
                        elif domain == "sleep":
                            stats, dates = await self._sync_sleep(
                                repo,
                                gdsp,
                                cursors,
                                default_since,
                                tz_q,
                                tz_offset_min,
                                device_mac,
                                owner_user_id,
                                run_id,
                            )
                            touched_dates.update(dates)
                            result.domain_stats.append(stats)
                        elif domain == "spo2":
                            stats, dates = await self._sync_spo2(
                                repo,
                                gdsp,
                                cursors,
                                default_since,
                                tz_q,
                                tz_offset_min,
                                device_mac,
                                owner_user_id,
                                run_id,
                            )
                            touched_dates.update(dates)
                            result.domain_stats.append(stats)
                        elif domain == "stress":
                            stats, dates = await self._sync_stress(
                                repo,
                                gdsp,
                                cursors,
                                default_since,
                                tz_q,
                                tz_offset_min,
                                device_mac,
                                owner_user_id,
                                run_id,
                            )
                            touched_dates.update(dates)
                            result.domain_stats.append(stats)
                        elif domain == "hrv":
                            stats, dates = await self._sync_hrv(
                                repo,
                                gdsp,
                                cursors,
                                default_since,
                                tz_q,
                                tz_offset_min,
                                device_mac,
                                owner_user_id,
                                run_id,
                                now_utc,
                            )
                            touched_dates.update(dates)
                            result.domain_stats.append(stats)
                    except Exception as exc:
                        LOGGER.warning("Helio Strap domain %s sync failed: %s", domain, exc)
                        result.errors[domain] = str(exc)
                        repo.record_domain_log(
                            run_id,
                            WriteStats(
                                domain=domain,
                                fetched_raw=0,
                                valid_records=0,
                                skipped_invalid=0,
                                inserted=0,
                                updated=0,
                                unchanged=0,
                            ),
                            status="failed",
                            error_message=str(exc),
                        )

                # Milestone 2 extended streams (best-effort; never fail canonical sync if absent)
                if domains is None:
                    with contextlib.suppress(Exception):
                        st_dates = await self._sync_skin_temp(
                            repo,
                            gdsp,
                            cursors,
                            default_since,
                            tz_q,
                            tz_offset_min,
                            device_mac,
                            owner_user_id,
                            run_id,
                            now_utc,
                        )
                        touched_dates.update(st_dates)
                    with contextlib.suppress(Exception):
                        await self._sync_respiratory_rate(
                            repo,
                            gdsp,
                            cursors,
                            default_since,
                            tz_q,
                            tz_offset_min,
                            device_mac,
                            owner_user_id,
                            run_id,
                        )
                    with contextlib.suppress(Exception):
                        alerts = await self._sync_readiness_and_anomalies(
                            repo,
                            chv2,
                            gdsp,
                            cursors,
                            default_since,
                            tz_q,
                            tz_offset_min,
                            device_mac,
                            owner_user_id,
                            run_id,
                            now_utc,
                        )
                        result.alerts.extend(alerts)
                    with contextlib.suppress(Exception):
                        await self._sync_auto_workouts(
                            repo,
                            gdsp,
                            cursors,
                            default_since,
                            tz_q,
                            tz_offset_min,
                            device_mac,
                            owner_user_id,
                            now_utc,
                        )
                    with contextlib.suppress(Exception):
                        await self._reconcile_alarms(repo, chv2, device_mac, now_utc)
                    with contextlib.suppress(Exception):
                        await self._sync_user_biometrics(
                            repo, chv2, device_mac, owner_user_id, now_utc
                        )
            finally:
                await gdsp.stop()

            repo.save_device_gdsp_cursors(device_mac, cursors)

            if not result.errors:
                result.status = "completed"
            elif result.domain_stats:
                result.status = "partial"
            else:
                result.status = "failed"

            repo.finish_sync_run(
                run_id,
                status=result.status,
                error_message="; ".join(f"{k}: {v}" for k, v in result.errors.items()) or None,
            )

            if compute_energy:
                for dt_str in sorted(touched_dates):
                    with contextlib.suppress(Exception):
                        compute_energy_score_for_date(repo, owner_user_id, dt_str)

            return result
        finally:
            await chv2.stop()

    async def _sync_battery(
        self,
        repo: WatchRepository,
        transport: ZeppGattTransportProtocol,
        device_mac: str,
        run_id: int,
        now_utc: int,
    ) -> tuple[WriteStats, list[Any]]:
        batt: ZeppBatteryInfo | None = None
        with contextlib.suppress(Exception):
            raw_huami = await transport.read_gatt_char(CHAR_HUAMI_BATTERY)
            batt = decode_huami_battery_00000006(raw_huami)
        if batt is None:
            raw_std = await transport.read_gatt_char(CHAR_STD_BATTERY)
            batt = decode_std_battery_0x2a19(raw_std)
        if batt is None:
            stats = WriteStats(
                domain="battery",
                fetched_raw=0,
                valid_records=0,
                skipped_invalid=0,
                inserted=0,
                updated=0,
                unchanged=0,
            )
            repo.record_domain_log(run_id, stats)
            return stats, []

        dto = BatteryReadingDTO(
            device_mac=device_mac,
            recorded_ts_utc=now_utc,
            level_pct=batt.level_pct,
            is_charging=batt.is_charging,
            source="poll",
        )
        stats = repo.upsert_battery_readings([dto], run_id=run_id)
        alerts = []
        alert = evaluate_low_battery(dto)
        if alert is not None:
            repo.upsert_alert(alert)
            alerts.append(alert)
        return stats, alerts

    async def _sync_configs(
        self,
        repo: WatchRepository,
        chv2: ChannelV2Client,
        device_mac: str,
        run_id: int,
        now_utc: int,
    ) -> WriteStats:
        actual_fields = await read_health_settings(chv2)
        desired_rows = repo.get_desired_device_configs(device_mac)

        to_write: list[tuple[int, int, Any]] = []
        applied_keys: list[str] = []

        for key, (fid, ftype) in _CONFIG_KEY_TO_HEALTH_FIELD.items():
            if fid in actual_fields:
                repo.upsert_device_config(
                    device_mac,
                    key,
                    {"value": actual_fields[fid], "field_id": fid},
                    now_utc=now_utc,
                )
            desired_row = desired_rows.get(key)
            if desired_row is None or desired_row.deleted_utc is not None:
                continue
            try:
                desired_payload = json.loads(desired_row.config_json)
            except ValueError:
                continue
            desired_val = desired_payload.get("value", desired_payload.get("enabled"))
            if desired_val is None and key == "hr_continuous":
                desired_val = desired_payload.get("interval_min")
            if desired_val is not None and actual_fields.get(fid) != desired_val:
                to_write.append((fid, ftype, desired_val))
                applied_keys.append(key)

        if to_write:
            await write_health_settings(chv2, to_write)
            refreshed = await read_health_settings(chv2)
            for key in applied_keys:
                fid, _ = _CONFIG_KEY_TO_HEALTH_FIELD[key]
                if fid in refreshed:
                    repo.upsert_device_config(
                        device_mac,
                        key,
                        {"value": refreshed[fid], "field_id": fid},
                        now_utc=now_utc,
                    )
                repo.mark_desired_config_applied(device_mac, key, applied_utc=now_utc)

        count = len(actual_fields)
        stats = WriteStats(
            domain="configs",
            fetched_raw=count,
            valid_records=count,
            skipped_invalid=0,
            inserted=0,
            updated=count,
            unchanged=0,
        )
        repo.record_domain_log(run_id, stats)
        return stats

    async def _sync_daily_summary(
        self,
        repo: WatchRepository,
        chv2: ChannelV2Client,
        device_mac: str,
        user_id: int,
        run_id: int,
        anchor_date: datetime.date,
        now_utc: int,
    ) -> tuple[WriteStats, ZeppRealtimeActivity | None]:
        resp = await chv2.request(
            MOD_REALTIME_ACTIVITY,
            b"\x03",
            expected_prefix=b"\x04",
            encrypted=False,
        )
        rt = decode_realtime_activity_mod22(resp)
        if rt is None:
            stats = WriteStats(
                domain="daily_summary",
                fetched_raw=0,
                valid_records=0,
                skipped_invalid=0,
                inserted=0,
                updated=0,
                unchanged=0,
            )
            repo.record_domain_log(run_id, stats)
            return stats, None

        dto = DailyActivitySummaryDTO(
            device_mac=device_mac,
            local_date=anchor_date.isoformat(),
            total_steps=rt.steps,
            running_steps=0,
            calories=rt.calories_kcal,
            distance_m=rt.distance_m,
            active_seconds=0,
            updated_utc=now_utc,
        )
        stats = repo.upsert_daily_summary(dto, user_id=user_id, run_id=run_id)
        return stats, rt

    async def _fetch_activity_0x01(
        self,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
    ) -> list[ZeppActivityMinute]:
        cursor_key = f"0x{GDSP_STREAM_ACTIVITY:02x}"
        start_utc = cursors.get(cursor_key, default_since)
        all_recs: list[ZeppActivityMinute] = []

        def _advance(seg: GdspSegment) -> int | None:
            count = len(seg.raw_bytes) // 8
            if count <= 0:
                return None
            return seg.header.start_ts_utc + count * 60

        segments, next_cursor = await gdsp.fetch_paginated(
            GDSP_STREAM_ACTIVITY, start_utc, advance_cursor=_advance, tz_quarter_hours=tz_q
        )
        for seg in segments:
            all_recs.extend(decode_activity_0x01(seg.raw_bytes, seg.header.start_ts_utc))
        if segments and next_cursor > start_utc:
            cursors[cursor_key] = next_cursor
        return all_recs

    async def _sync_sleep(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
    ) -> tuple[WriteStats, set[str]]:
        cursor_key = f"0x{GDSP_STREAM_SLEEP_RESULT:02x}"
        start_utc = cursors.get(cursor_key, default_since)
        all_recs: list[ZeppSleepResult] = []

        def _advance(seg: GdspSegment) -> int | None:
            parsed = decode_sleep_0x48(seg.raw_bytes)
            return (parsed[-1].ts_utc + 60) if parsed else None

        segments, next_cursor = await gdsp.fetch_paginated(
            GDSP_STREAM_SLEEP_RESULT, start_utc, advance_cursor=_advance, tz_quarter_hours=tz_q
        )
        for seg in segments:
            all_recs.extend(decode_sleep_0x48(seg.raw_bytes))
        if segments and next_cursor > start_utc:
            cursors[cursor_key] = next_cursor

        sessions = convert_sleep_0x48_to_sessions(all_recs, device_mac, tz_offset_min)
        stats = repo.upsert_sleep_sessions(
            sessions,
            fetched_raw=len(all_recs),
            skipped_invalid=0,
            user_id=user_id,
            run_id=run_id,
        )
        return stats, {s.local_date for s in sessions}

    async def _sync_spo2(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
    ) -> tuple[WriteStats, set[str]]:
        cursor_key = f"0x{GDSP_STREAM_SPO2:02x}"
        start_utc = cursors.get(cursor_key, default_since)
        all_recs: list[ZeppSpO2Record] = []

        def _advance(seg: GdspSegment) -> int | None:
            parsed = decode_spo2_0x25(seg.raw_bytes)
            return (parsed[-1].ts_utc + 30) if parsed else None

        segments, next_cursor = await gdsp.fetch_paginated(
            GDSP_STREAM_SPO2, start_utc, advance_cursor=_advance, tz_quarter_hours=tz_q
        )
        for seg in segments:
            all_recs.extend(decode_spo2_0x25(seg.raw_bytes))
        if segments and next_cursor > start_utc:
            cursors[cursor_key] = next_cursor

        dtos = rollup_spo2_0x25_to_hourly(all_recs, device_mac, tz_offset_min)
        stats = repo.upsert_spo2_hourly(
            dtos,
            fetched_raw=len(all_recs),
            skipped_invalid=0,
            user_id=user_id,
            run_id=run_id,
        )
        # Also persist high-res SpO2 readings (5m / spot)
        spo2_reading_dtos = [
            SpO2ReadingDTO(
                device_mac=device_mac,
                measured_ts_utc=rec.ts_utc,
                local_date=_local_date_and_minute(rec.ts_utc, tz_offset_min)[0],
                tz_offset_min=tz_offset_min,
                spo2_pct=rec.spo2_pct,
                source="allday_5m" if rec.is_auto else "spot",
            )
            for rec in all_recs
        ]
        if spo2_reading_dtos:
            repo.upsert_spo2_readings(
                spo2_reading_dtos,
                fetched_raw=len(all_recs),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        return stats, {d.local_date for d in dtos}

    async def _sync_stress(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
    ) -> tuple[WriteStats, set[str]]:
        cursor_key = f"0x{GDSP_STREAM_ALLDAY_STRESS:02x}"
        start_utc = cursors.get(cursor_key, default_since)
        all_recs: list[ZeppStressMinute] = []

        def _advance(seg: GdspSegment) -> int | None:
            if not seg.raw_bytes:
                return None
            return seg.header.start_ts_utc + len(seg.raw_bytes) * 60 + 1

        segments, next_cursor = await gdsp.fetch_paginated(
            GDSP_STREAM_ALLDAY_STRESS, start_utc, advance_cursor=_advance, tz_quarter_hours=tz_q
        )
        for seg in segments:
            all_recs.extend(decode_stress_0x13(seg.raw_bytes, seg.header.start_ts_utc))
        if segments and next_cursor > start_utc:
            cursors[cursor_key] = next_cursor

        dtos = rollup_stress_0x13_to_30m(all_recs, device_mac, tz_offset_min)
        stats = repo.upsert_stress_30m(
            dtos,
            fetched_raw=len(all_recs),
            skipped_invalid=0,
            user_id=user_id,
            run_id=run_id,
        )
        stress1m_dtos = [
            Stress1mDTO(
                device_mac=device_mac,
                local_date=_local_date_and_minute(rec.ts_utc, tz_offset_min)[0],
                minute_index=_local_date_and_minute(rec.ts_utc, tz_offset_min)[1],
                bucket_ts_utc=(
                    _local_date_and_minute(rec.ts_utc, tz_offset_min)[2]
                    + _local_date_and_minute(rec.ts_utc, tz_offset_min)[1] * 60
                ),
                tz_offset_min=tz_offset_min,
                stress_value=rec.stress_value,
            )
            for rec in all_recs
        ]
        if stress1m_dtos:
            repo.upsert_stress_1m(
                stress1m_dtos,
                fetched_raw=len(all_recs),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        return stats, {d.local_date for d in dtos}

    async def _sync_hrv(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
        now_utc: int,
    ) -> tuple[WriteStats, set[str]]:
        cursor_key = f"0x{GDSP_STREAM_HRV:02x}"
        start_utc = cursors.get(cursor_key, default_since)
        all_recs: list[ZeppHrvRmssdRecord] = []

        def _advance(seg: GdspSegment) -> int | None:
            parsed = decode_hrv_0x49(seg.raw_bytes)
            return (parsed[-1].ts_utc + 60) if parsed else None

        segments, next_cursor = await gdsp.fetch_paginated(
            GDSP_STREAM_HRV, start_utc, advance_cursor=_advance, tz_quarter_hours=tz_q
        )
        for seg in segments:
            all_recs.extend(decode_hrv_0x49(seg.raw_bytes))
        if segments and next_cursor > start_utc:
            cursors[cursor_key] = next_cursor

        dtos = rollup_hrv_0x49_to_30m(all_recs, device_mac, tz_offset_min)
        stats = repo.upsert_hrv_30m(
            dtos,
            fetched_raw=len(all_recs),
            skipped_invalid=0,
            user_id=user_id,
            run_id=run_id,
        )

        # Also fetch 0x4E SDNN and persist overnight RMSSD/SDNN into daily_readiness_metrics
        sdnn_recs: list[ZeppHrvSdnnRecord] = []
        with contextlib.suppress(Exception):
            sdnn_key = f"0x{GDSP_STREAM_HRV_SDNN:02x}"
            sdnn_start = cursors.get(sdnn_key, default_since)

            def _adv_sdnn(seg: GdspSegment) -> int | None:
                parsed = decode_hrv_sdnn_0x4e(seg.raw_bytes)
                return (parsed[-1].ts_utc + 60) if parsed else None

            s_segs, s_next = await gdsp.fetch_paginated(
                GDSP_STREAM_HRV_SDNN, sdnn_start, advance_cursor=_adv_sdnn, tz_quarter_hours=tz_q
            )
            for seg in s_segs:
                sdnn_recs.extend(decode_hrv_sdnn_0x4e(seg.raw_bytes))
            if s_segs and s_next > sdnn_start:
                cursors[sdnn_key] = s_next

        rmssd_by_day: dict[str, list[int]] = defaultdict(list)
        for r in all_recs:
            ld = _local_date_and_minute(r.ts_utc, tz_offset_min)[0]
            rmssd_by_day[ld].append(r.rmssd_ms)
        sdnn_by_day: dict[str, list[int]] = defaultdict(list)
        for s in sdnn_recs:
            ld = _local_date_and_minute(s.ts_utc, tz_offset_min)[0]
            sdnn_by_day[ld].append(s.sdnn_ms)
        readiness_dtos: list[DailyReadinessMetricDTO] = []
        for ld in sorted(set(rmssd_by_day) | set(sdnn_by_day)):
            rm_vals = rmssd_by_day.get(ld)
            sd_vals = sdnn_by_day.get(ld)
            readiness_dtos.append(
                DailyReadinessMetricDTO(
                    device_mac=device_mac,
                    local_date=ld,
                    overnight_hrv_rmssd=round(sum(rm_vals) / len(rm_vals), 1) if rm_vals else None,
                    overnight_hrv_sdnn=round(sum(sd_vals) / len(sd_vals), 1) if sd_vals else None,
                    updated_utc=now_utc,
                )
            )
        if readiness_dtos:
            repo.upsert_daily_readiness_metrics(
                readiness_dtos,
                fetched_raw=len(readiness_dtos),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )

        return stats, {d.local_date for d in dtos}

    async def _sync_hr_1s_and_sport(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
    ) -> set[str]:
        blocks: list[ZeppSecHrBlock] = []
        sport_samples: list[ZeppSecHrSample] = []

        with contextlib.suppress(Exception):
            k57 = f"0x{GDSP_STREAM_SECHRV2:02x}"
            start57 = cursors.get(k57, default_since)

            def _adv57(seg: GdspSegment) -> int | None:
                parsed = decode_sechrv2_0x57(seg.raw_bytes)
                return (parsed[-1].start_ts_utc + parsed[-1].sample_count) if parsed else None

            segs57, next57 = await gdsp.fetch_paginated(
                GDSP_STREAM_SECHRV2, start57, advance_cursor=_adv57, tz_quarter_hours=tz_q
            )
            for seg in segs57:
                blocks.extend(decode_sechrv2_0x57(seg.raw_bytes))
            if segs57 and next57 > start57:
                cursors[k57] = next57

        with contextlib.suppress(Exception):
            k55 = f"0x{GDSP_STREAM_IWDC_SPORT_HR:02x}"
            start55 = cursors.get(k55, default_since)

            def _adv55(seg: GdspSegment) -> int | None:
                parsed = decode_iwdc_sport_hr_0x55(seg.raw_bytes)
                return (parsed[-1].ts_utc + 1) if parsed else None

            segs55, next55 = await gdsp.fetch_paginated(
                GDSP_STREAM_IWDC_SPORT_HR, start55, advance_cursor=_adv55, tz_quarter_hours=tz_q
            )
            for seg in segs55:
                sport_samples.extend(decode_iwdc_sport_hr_0x55(seg.raw_bytes))
            if segs55 and next55 > start55:
                cursors[k55] = next55

        blk_dtos, hr1m_dtos = convert_sechrv2_to_1s_and_1m(
            blocks, sport_samples, device_mac, tz_offset_min
        )
        if blk_dtos:
            repo.upsert_heart_rate_1s_blocks(
                blk_dtos,
                fetched_raw=len(blocks),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        if hr1m_dtos:
            repo.upsert_heart_rate_1m(
                hr1m_dtos,
                fetched_raw=len(hr1m_dtos),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        return {d.local_date for d in blk_dtos} | {d.local_date for d in hr1m_dtos}

    async def _sync_skin_temp(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
        now_utc: int,
    ) -> set[str]:
        key = f"0x{GDSP_STREAM_WRIST_TEMP:02x}"
        start_utc = cursors.get(key, default_since)
        all_recs: list[ZeppWristTempMinute] = []

        def _adv(seg: GdspSegment) -> int | None:
            cnt = len(seg.raw_bytes) // 8
            return (seg.header.start_ts_utc + cnt * 60) if cnt > 0 else None

        segs, next_c = await gdsp.fetch_paginated(
            GDSP_STREAM_WRIST_TEMP, start_utc, advance_cursor=_adv, tz_quarter_hours=tz_q
        )
        for seg in segs:
            all_recs.extend(decode_wrist_temp_0x2e(seg.raw_bytes, seg.header.start_ts_utc))
        if segs and next_c > start_utc:
            cursors[key] = next_c

        if not all_recs:
            return set()

        dtos: list[SkinTemperature1mDTO] = []
        by_day: dict[str, list[float]] = defaultdict(list)
        for rec in all_recs:
            ld, m_idx, mid = _local_date_and_minute(rec.ts_utc, tz_offset_min)
            dtos.append(
                SkinTemperature1mDTO(
                    device_mac=device_mac,
                    local_date=ld,
                    minute_index=m_idx,
                    bucket_ts_utc=mid + m_idx * 60,
                    tz_offset_min=tz_offset_min,
                    temp_c=rec.temp_c,
                    flags=rec.flags,
                )
            )
            by_day[ld].append(rec.temp_c)

        repo.upsert_skin_temperature_1m(
            dtos, fetched_raw=len(all_recs), skipped_invalid=0, user_id=user_id, run_id=run_id
        )
        daily_dtos = [
            DailyReadinessMetricDTO(
                device_mac=device_mac,
                local_date=ld,
                avg_skin_temp_c=round(sum(vals) / len(vals), 2),
                updated_utc=now_utc,
            )
            for ld, vals in sorted(by_day.items())
        ]
        if daily_dtos:
            repo.upsert_daily_readiness_metrics(
                daily_dtos,
                fetched_raw=len(daily_dtos),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        return set(by_day.keys())

    async def _sync_respiratory_rate(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
    ) -> None:
        all_recs: list[ZeppRespRateRecord] = []
        for stream_id, decoder in (
            (GDSP_STREAM_RESP_RATE, decode_resp_rate_0x38),
            (GDSP_STREAM_RESP_EVENT, decode_resp_event_0x39),
        ):
            with contextlib.suppress(Exception):
                k = f"0x{stream_id:02x}"
                start_u = cursors.get(k, default_since)

                def _adv(seg: GdspSegment, _dec: Any = decoder) -> int | None:
                    parsed = _dec(seg.raw_bytes)
                    return (parsed[-1].ts_utc + 1) if parsed else None

                segs, next_c = await gdsp.fetch_paginated(
                    stream_id, start_u, advance_cursor=_adv, tz_quarter_hours=tz_q
                )
                for seg in segs:
                    all_recs.extend(decoder(seg.raw_bytes))
                if segs and next_c > start_u:
                    cursors[k] = next_c

        if not all_recs:
            return
        dtos = [
            SleepRespiratoryRateDTO(
                device_mac=device_mac,
                measured_ts_utc=rec.ts_utc,
                local_date=_local_date_and_minute(rec.ts_utc, tz_offset_min)[0],
                tz_offset_min=tz_offset_min,
                breaths_per_min=rec.breaths_per_min,
                is_event=rec.is_event,
                snr=rec.snr,
            )
            for rec in all_recs
        ]
        repo.upsert_sleep_respiratory_rate(
            dtos, fetched_raw=len(all_recs), skipped_invalid=0, user_id=user_id, run_id=run_id
        )

    async def _sync_readiness_and_anomalies(
        self,
        repo: WatchRepository,
        chv2: ChannelV2Client,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        run_id: int,
        now_utc: int,
    ) -> list[DeviceAlertDTO]:
        alerts: list[DeviceAlertDTO] = []
        readiness_dtos: list[DailyReadinessMetricDTO] = []

        # 0x3A Resting Heart Rate
        with contextlib.suppress(Exception):
            k = f"0x{GDSP_STREAM_RHR:02x}"
            start_u = cursors.get(k, default_since)
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_RHR,
                start_u,
                advance_cursor=lambda s: (
                    (decode_rhr_0x3a(s.raw_bytes)[-1].ts_utc + 1)
                    if decode_rhr_0x3a(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                for rhr_rec in decode_rhr_0x3a(seg.raw_bytes):
                    ld = _local_date_and_minute(rhr_rec.ts_utc, tz_offset_min)[0]
                    readiness_dtos.append(
                        DailyReadinessMetricDTO(
                            device_mac=device_mac,
                            local_date=ld,
                            resting_hr_bpm=rhr_rec.rhr_bpm,
                            updated_utc=now_utc,
                        )
                    )
            if segs and next_c > start_u:
                cursors[k] = next_c

        # 0x3D Daily Max Exercise HR
        with contextlib.suppress(Exception):
            k = f"0x{GDSP_STREAM_DAILY_MAX_HR:02x}"
            start_u = cursors.get(k, default_since)
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_DAILY_MAX_HR,
                start_u,
                advance_cursor=lambda s: (
                    (decode_daily_max_hr_0x3d(s.raw_bytes)[-1].ts_utc + 1)
                    if decode_daily_max_hr_0x3d(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                for max_hr_rec in decode_daily_max_hr_0x3d(seg.raw_bytes):
                    ld = _local_date_and_minute(max_hr_rec.ts_utc, tz_offset_min)[0]
                    readiness_dtos.append(
                        DailyReadinessMetricDTO(
                            device_mac=device_mac,
                            local_date=ld,
                            max_exercise_hr_bpm=max_hr_rec.max_hr_bpm,
                            updated_utc=now_utc,
                        )
                    )
            if segs and next_c > start_u:
                cursors[k] = next_c

        # 0x0D PAI (single segment)
        with contextlib.suppress(Exception):
            seg_pai = await gdsp.fetch_segment(
                GDSP_STREAM_PAI, default_since, tz_quarter_hours=tz_q
            )
            if seg_pai is not None:
                for pai_rec in decode_pai_0x0d(seg_pai.raw_bytes):
                    ld = _local_date_and_minute(pai_rec.ts_utc, tz_offset_min)[0]
                    readiness_dtos.append(
                        DailyReadinessMetricDTO(
                            device_mac=device_mac,
                            local_date=ld,
                            pai_score=pai_rec.total_pai,
                            updated_utc=now_utc,
                        )
                    )

        # 0x11 AFib results -> readiness count + device_alerts
        with contextlib.suppress(Exception):
            k = f"0x{GDSP_STREAM_AF_RESULT:02x}"
            start_u = cursors.get(k, default_since)
            af_recs: list[ZeppAfResultRecord] = []
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_AF_RESULT,
                start_u,
                advance_cursor=lambda s: (
                    (decode_af_result_0x11(s.raw_bytes)[-1].ts_utc + 60)
                    if decode_af_result_0x11(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                af_recs.extend(decode_af_result_0x11(seg.raw_bytes))
            if segs and next_c > start_u:
                cursors[k] = next_c
            af_by_day: dict[str, int] = defaultdict(int)
            af_total_by_day: dict[str, int] = defaultdict(int)
            af_bad_signal_by_day: dict[str, int] = defaultdict(int)
            af_day_midnight: dict[str, int] = {}
            for af_rec in af_recs:
                ld, _min_of_day, midnight_ts = _local_date_and_minute(af_rec.ts_utc, tz_offset_min)
                af_total_by_day[ld] += 1
                af_day_midnight[ld] = midnight_ts
                if af_rec.result_code == 3:
                    af_bad_signal_by_day[ld] += 1
                if af_rec.is_afib_positive:
                    af_by_day[ld] += 1
                    alert = DeviceAlertDTO(
                        device_mac=device_mac,
                        alert_type="afib",
                        triggered_ts_utc=af_rec.ts_utc,
                        value=float(af_rec.result_code),
                        message=(
                            f"Irregular heart rhythm / AFib indicator (code {af_rec.result_code})"
                        ),
                    )
                    repo.upsert_alert(alert)
                    alerts.append(alert)
            # Emit one daily wear-fit notice when >=30% of 0x11 checks show BAD_SIGNAL (code 3)
            for ld, total_cnt in af_total_by_day.items():
                bad_cnt = af_bad_signal_by_day.get(ld, 0)
                if total_cnt >= 30 and bad_cnt / total_cnt >= 0.30:
                    bad_pct = round(100.0 * bad_cnt / total_cnt, 1)
                    wear_alert = DeviceAlertDTO(
                        device_mac=device_mac,
                        alert_type="wear_fit",
                        triggered_ts_utc=af_day_midnight[ld],
                        value=bad_pct,
                        message=(
                            f"Weak strap fit / PPG signal ({bad_pct:.0f}% poor signal "
                            f"readings — check strap tightness)"
                        ),
                    )
                    repo.upsert_alert(wear_alert)
                    alerts.append(wear_alert)
            for ld, cnt in af_by_day.items():
                readiness_dtos.append(
                    DailyReadinessMetricDTO(
                        device_mac=device_mac,
                        local_date=ld,
                        afib_event_count=cnt,
                        updated_utc=now_utc,
                    )
                )

        # 0x26 OSA SpO2, 0x27 OSA Events, 0x4A OSA Result
        with contextlib.suppress(Exception):
            k26 = f"0x{GDSP_STREAM_OSA_SPO2:02x}"
            s26 = cursors.get(k26, default_since)
            osa_spo2: list[ZeppOsaSpO2Record] = []
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_OSA_SPO2,
                s26,
                advance_cursor=lambda s: (
                    (decode_osa_spo2_0x26(s.raw_bytes)[-1].ts_utc + 30)
                    if decode_osa_spo2_0x26(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                osa_spo2.extend(decode_osa_spo2_0x26(seg.raw_bytes))
            if segs and next_c > s26:
                cursors[k26] = next_c
            if osa_spo2:
                repo.upsert_spo2_readings(
                    [
                        SpO2ReadingDTO(
                            device_mac=device_mac,
                            measured_ts_utc=r.ts_utc,
                            local_date=_local_date_and_minute(r.ts_utc, tz_offset_min)[0],
                            tz_offset_min=tz_offset_min,
                            spo2_pct=r.spo2_pct,
                            source="osa_overnight",
                        )
                        for r in osa_spo2
                    ],
                    fetched_raw=len(osa_spo2),
                    skipped_invalid=0,
                    user_id=user_id,
                    run_id=run_id,
                )

        with contextlib.suppress(Exception):
            k27 = f"0x{GDSP_STREAM_OSA_EVENT:02x}"
            s27 = cursors.get(k27, default_since)
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_OSA_EVENT,
                s27,
                advance_cursor=lambda s: (
                    (decode_osa_event_0x27(s.raw_bytes)[-1].ts_utc + 30)
                    if decode_osa_event_0x27(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                for ev in decode_osa_event_0x27(seg.raw_bytes):
                    alert = DeviceAlertDTO(
                        device_mac=device_mac,
                        alert_type="osa",
                        triggered_ts_utc=ev.ts_utc,
                        value=float(ev.spo2_decrease),
                        message=f"Overnight SpO2 desaturation event (-{ev.spo2_decrease}%)",
                    )
                    repo.upsert_alert(alert)
                    alerts.append(alert)
            if segs and next_c > s27:
                cursors[k27] = next_c

        with contextlib.suppress(Exception):
            k4a = f"0x{GDSP_STREAM_OSA_RESULT:02x}"
            s4a = cursors.get(k4a, default_since)
            segs, next_c = await gdsp.fetch_paginated(
                GDSP_STREAM_OSA_RESULT,
                s4a,
                advance_cursor=lambda s: (
                    (decode_osa_result_0x4a(s.raw_bytes)[-1].belong_time_utc + 60)
                    if decode_osa_result_0x4a(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs:
                for res in decode_osa_result_0x4a(seg.raw_bytes):
                    ld = _local_date_and_minute(res.belong_time_utc, tz_offset_min)[0]
                    readiness_dtos.append(
                        DailyReadinessMetricDTO(
                            device_mac=device_mac,
                            local_date=ld,
                            osa_odi=res.odi_refined,
                            osa_score=min(100, res.odi_score),
                            updated_utc=now_utc,
                        )
                    )
            if segs and next_c > s4a:
                cursors[k4a] = next_c

        # Mod 73 ReadinessScore (BioCharge)
        with contextlib.suppress(Exception):
            scores = await read_readiness_scores(chv2, default_since)
            for sc in scores:
                ld = _local_date_and_minute(sc.ts_utc, tz_offset_min)[0]
                readiness_dtos.append(
                    DailyReadinessMetricDTO(
                        device_mac=device_mac,
                        local_date=ld,
                        biocharge_score=sc.readiness_score,
                        resting_hr_bpm=sc.sleep_rhr,
                        updated_utc=now_utc,
                    )
                )

        if readiness_dtos:
            repo.upsert_daily_readiness_metrics(
                readiness_dtos,
                fetched_raw=len(readiness_dtos),
                skipped_invalid=0,
                user_id=user_id,
                run_id=run_id,
            )
        return alerts

    async def _sync_auto_workouts(
        self,
        repo: WatchRepository,
        gdsp: GdspClient,
        cursors: dict[str, int],
        default_since: int,
        tz_q: int,
        tz_offset_min: int,
        device_mac: str,
        user_id: int,
        now_utc: int,
    ) -> int:
        summaries: list[ZeppWorkoutSummary] = []
        details: list[ZeppWorkoutDetail] = []
        sport_effect: ZeppSportEffect | None = None
        recovery_hrs: list[ZeppRecoveryHrRecord] = []

        with contextlib.suppress(Exception):
            seg05 = await gdsp.fetch_segment(
                GDSP_STREAM_GPS_SUMMARY, default_since, tz_quarter_hours=tz_q
            )
            if seg05 is not None:
                summaries.extend(decode_gps_summary_0x05(seg05.raw_bytes))

        with contextlib.suppress(Exception):
            seg06 = await gdsp.fetch_segment(
                GDSP_STREAM_GPS_DETAIL, default_since, tz_quarter_hours=tz_q
            )
            if seg06 is not None:
                det = decode_gps_detail_0x06(seg06.raw_bytes)
                if det.hr_samples:
                    details.append(det)

        with contextlib.suppress(Exception):
            seg3b = await gdsp.fetch_segment(
                GDSP_STREAM_SPORTS_EFFECT, default_since, tz_quarter_hours=tz_q
            )
            if seg3b is not None:
                sport_effect = decode_sports_effect_0x3b(seg3b.raw_bytes)

        with contextlib.suppress(Exception):
            k46 = f"0x{GDSP_STREAM_RECOVERY_HR:02x}"
            s46 = cursors.get(k46, default_since)
            segs46, next46 = await gdsp.fetch_paginated(
                GDSP_STREAM_RECOVERY_HR,
                s46,
                advance_cursor=lambda s: (
                    (decode_recovery_hr_0x46(s.raw_bytes)[-1].ts_utc + 1)
                    if decode_recovery_hr_0x46(s.raw_bytes)
                    else None
                ),
                tz_quarter_hours=tz_q,
            )
            for seg in segs46:
                recovery_hrs.extend(decode_recovery_hr_0x46(seg.raw_bytes))
            if segs46 and next46 > s46:
                cursors[k46] = next46

        # If 0x06 detail exists without 0x05 summary, synthesize a summary from detail HR samples
        if not summaries and details:
            for det in details:
                if not det.hr_samples:
                    continue
                first_s = det.hr_samples[0][0] // 1000
                last_s = det.hr_samples[-1][0] // 1000
                bpms = [b for _, b in det.hr_samples]
                summaries.append(
                    ZeppWorkoutSummary(
                        start_ts_utc=first_s,
                        duration_sec=max(1, last_s - first_s),
                        avg_hr_bpm=round(sum(bpms) / len(bpms)),
                        max_hr_bpm=max(bpms),
                        min_hr_bpm=min(bpms),
                    )
                )

        imported = 0
        for summary in summaries:
            end_ts = summary.start_ts_utc + max(summary.duration_sec, 60)
            matched_hr: list[tuple[int, int]] = []
            for det in details:
                for ts_ms, bpm in det.hr_samples:
                    ts_s = ts_ms // 1000
                    if summary.start_ts_utc - 300 <= ts_s <= end_ts + 300:
                        matched_hr.append((ts_s, bpm))
            notes_parts = ["source=ble_wearable"]
            if sport_effect and sport_effect.aerobic_te is not None:
                notes_parts.append(f"aerobic_te={sport_effect.aerobic_te}")
            if summary.training_load is not None:
                notes_parts.append(f"load={summary.training_load}")
            if recovery_hrs:
                rec0 = recovery_hrs[0]
                if rec0.samples:
                    notes_parts.append(f"recovery_hr_drop={rec0.samples[0] - rec0.samples[-1]}bpm")
            ld = _local_date_and_minute(summary.start_ts_utc, tz_offset_min)[0]
            _, status = repo.upsert_auto_workout_session(
                user_id=user_id,
                device_mac=device_mac,
                local_date=ld,
                tz_offset_min=tz_offset_min,
                workout_type="cardio",
                workout_subtype="auto_wearable",
                title="Auto-Detected Workout (Helio Strap)",
                start_ts_utc=summary.start_ts_utc,
                end_ts_utc=end_ts,
                active_duration_sec=summary.duration_sec,
                calories_burned=summary.calories_kcal,
                distance_m=summary.distance_m,
                avg_speed_kmh=summary.avg_speed_kmh,
                avg_hr_bpm=summary.avg_hr_bpm,
                max_hr_bpm=summary.max_hr_bpm,
                min_hr_bpm=summary.min_hr_bpm,
                notes="; ".join(notes_parts),
                hr_samples=matched_hr,
                now_utc=now_utc,
            )
            if status == "inserted":
                imported += 1
        return imported

    async def _reconcile_alarms(
        self,
        repo: WatchRepository,
        chv2: ChannelV2Client,
        device_mac: str,
        now_utc: int,
    ) -> None:
        strap_alarms = await list_alarms(chv2)
        strap_by_slot = {a.alarm_id: a for a in strap_alarms}
        db_alarms = repo.get_device_alarms(device_mac, include_deleted=True)

        to_add: list[ZeppAlarmRecord] = []
        to_mod: list[ZeppAlarmRecord] = []
        to_del: list[int] = []
        applied_slots: list[int] = []

        for row in db_alarms:
            if row.deleted_utc is not None:
                if row.alarm_slot in strap_by_slot:
                    to_del.append(row.alarm_slot)
                continue
            if row.desired_state_json is None:
                continue
            try:
                desired = json.loads(row.desired_state_json)
            except ValueError:
                continue
            rec = ZeppAlarmRecord(
                alarm_id=row.alarm_slot,
                hour=int(desired.get("hour", row.hour)),
                minute=int(desired.get("minute", row.minute)),
                repeat_mask=int(desired.get("repeat_mask", row.repeat_mask)),
                enabled=bool(desired.get("enabled", bool(row.enabled))),
                snooze=bool(desired.get("snooze", bool(row.snooze))),
                title=str(desired.get("title", row.title)),
            )
            cur = strap_by_slot.get(row.alarm_slot)
            if cur is None:
                to_add.append(rec)
                applied_slots.append(row.alarm_slot)
            elif (
                cur.hour != rec.hour
                or cur.minute != rec.minute
                or cur.repeat_mask != rec.repeat_mask
                or cur.enabled != rec.enabled
                or cur.snooze != rec.snooze
                or cur.title != rec.title
            ):
                to_mod.append(rec)
                applied_slots.append(row.alarm_slot)

        if to_del:
            await delete_alarms(chv2, to_del)
        if to_add:
            await add_alarms(chv2, to_add)
        if to_mod:
            await modify_alarms(chv2, to_mod)

        # Refresh actual alarms from strap into device_alarms
        final_alarms = await list_alarms(chv2)
        if final_alarms:
            applied_set = set(applied_slots)
            repo.upsert_device_alarms(
                [
                    DeviceAlarmDTO(
                        device_mac=device_mac,
                        alarm_slot=a.alarm_id,
                        hour=a.hour,
                        minute=a.minute,
                        repeat_mask=a.repeat_mask,
                        enabled=a.enabled,
                        snooze=a.snooze,
                        title=a.title,
                        applied_utc=now_utc if a.alarm_id in applied_set else None,
                        updated_utc=now_utc,
                    )
                    for a in final_alarms
                ]
            )

    async def _sync_user_biometrics(
        self,
        repo: WatchRepository,
        chv2: ChannelV2Client,
        device_mac: str,
        user_id: int,
        now_utc: int,
    ) -> None:
        user = repo.get_user(user_id)
        if user is None:
            return
        latest_weight: float | None = None
        with repo.session() as sess:
            w_row = sess.scalar(
                select(BodyWeightLog)
                .where(
                    BodyWeightLog.user_id == user_id,
                    BodyWeightLog.deleted_utc.is_(None),
                )
                .order_by(BodyWeightLog.measured_ts_utc.desc())
                .limit(1)
            )
            if w_row is not None:
                latest_weight = float(w_row.weight_kg)

        base_hash = compute_profile_sync_hash(user.birth_date, user.sex, user.height_cm)
        weight_str = f"{round(latest_weight, 1):.1f}" if latest_weight is not None else ""
        full_hash = hashlib.sha256(f"{base_hash}|{weight_str}".encode()).hexdigest()

        existing_cfgs = repo.get_device_configs(device_mac)
        if "user_biometrics_hash" in existing_cfgs:
            try:
                prev = json.loads(existing_cfgs["user_biometrics_hash"].config_json)
                if prev.get("hash") == full_hash:
                    return
            except ValueError:
                pass

        if not any((user.birth_date, user.sex, user.height_cm, latest_weight)):
            return

        await write_user_biometrics(
            chv2,
            birth_date=user.birth_date,
            sex=user.sex,
            height_cm=user.height_cm,
            weight_kg=latest_weight,
        )
        repo.upsert_device_config(
            device_mac,
            "user_biometrics_hash",
            {"hash": full_hash},
            now_utc=now_utc,
        )

    async def find_device_with_transport(
        self,
        transport: ZeppGattTransportProtocol,
        *,
        auth_key: bytes,
        client_priv_24: bytes | None = None,
    ) -> str:
        chv2 = ChannelV2Client(transport)
        await chv2.start()
        try:
            await chv2.authenticate(auth_key, client_priv_24=client_priv_24)
            await trigger_vibrate(chv2)
            return "MotorVibrateModule (Mod 24) vibration sent"
        finally:
            await chv2.stop()

    async def find_device(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        secret_store: DeviceSecretStore | None = None,
    ) -> str:
        auth_key = self._require_auth_key(device_mac, secret_store)
        resolved_cached = cached_address or self._last_seen_addresses.get(device_mac)
        async with BleakZeppTransport(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=resolved_cached,
            adapter=adapter,
            scan_timeout=connect_timeout,
        ) as transport:
            self._last_seen_addresses[device_mac] = transport.address
            return await self.find_device_with_transport(transport, auth_key=auth_key)

    async def vibrate(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        message: str | None = None,
        mode: str | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        secret_store: DeviceSecretStore | None = None,
    ) -> tuple[str, str]:
        _ = (message, mode)
        detail = await self.find_device(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=cached_address,
            adapter=adapter,
            connect_timeout=connect_timeout,
            secret_store=secret_store,
        )
        return ("motor_vibrate", detail)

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

from core.analytics.alerts import evaluate_low_battery
from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.discovery import PresenceResult, discover_watch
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
    GDSP_STREAM_ALLDAY_STRESS,
    GDSP_STREAM_HRV,
    GDSP_STREAM_SLEEP_RESULT,
    GDSP_STREAM_SPO2,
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
    read_health_settings,
    trigger_vibrate,
    write_current_time,
    write_health_settings,
)
from core.ble.zepp.decoders import (
    ZeppActivityMinute,
    ZeppBatteryInfo,
    ZeppHrvRmssdRecord,
    ZeppRealtimeActivity,
    ZeppSleepResult,
    ZeppSpO2Record,
    ZeppStressMinute,
    decode_activity_0x01,
    decode_hrv_0x49,
    decode_huami_battery_00000006,
    decode_realtime_activity_mod22,
    decode_sleep_0x48,
    decode_spo2_0x25,
    decode_std_battery_0x2a19,
    decode_stress_0x13,
)
from core.ble.zepp.gdsp import GdspClient, GdspSegment
from core.db.repository import WatchRepository
from core.schemas import (
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    DeviceInfoDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    SleepSegmentDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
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
            start_ts = rec.belong_time_utc + rec.main_start_min * 60
            end_ts = rec.belong_time_utc + rec.main_end_min * 60
            segs: list[SleepSegmentDTO] = []
            for idx, st in enumerate(rec.main_stages):
                dur = max(0, st.stop_offset_min - st.start_offset_min)
                segs.append(
                    SleepSegmentDTO(
                        seq_index=idx,
                        stage=st.stage,
                        raw_stage_code=st.raw_mode,
                        start_ts_utc=rec.belong_time_utc + st.start_offset_min * 60,
                        duration_min=dur,
                    )
                )
            seg_sig = json.dumps(
                [(s.stage, s.start_ts_utc, s.duration_min) for s in segs], separators=(",", ":")
            )
            seg_hash = hashlib.sha256(seg_sig.encode("utf-8")).hexdigest()
            total_min = rec.deep_min + rec.light_min + rec.rem_min
            if total_min == 0:
                total_min = max(0, rec.main_end_min - rec.main_start_min - rec.wake_min)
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
            nap_start = rec.belong_time_utc + nap.start_offset_min * 60
            nap_end = rec.belong_time_utc + nap.stop_offset_min * 60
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

        kwargs: dict[str, Any] = {"timeout": 20.0}
        if self._adapter:
            kwargs["adapter"] = self._adapter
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
        return stats, {d.local_date for d in dtos}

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

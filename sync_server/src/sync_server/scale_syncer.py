"""Sequential shared-adapter BLE smart scale sync scheduler with battery rate limits."""

from __future__ import annotations

import asyncio
import datetime as dt
import logging
import time
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from bleak import BleakClient

from core.ble.discovery import resolve_ble_adapter
from core.ble.scales import (
    BleScaleDriver,
    ScaleSecretStore,
    ScaleSyncResult,
    get_scale_driver,
)
from core.ble.scales.omron_wlp import BleakScaleTransport
from core.db.models import ScaleSyncSetting
from core.db.repository import WatchRepository

LOGGER = logging.getLogger(__name__)


@dataclass(slots=True)
class ScaleSyncOutcome:
    """Result of evaluating and optionally executing a scale BLE sync."""

    device_mac: str
    attempted: bool
    skipped_reason: str | None = None
    new_records: int = 0
    skipped_duplicate: int = 0
    battery_pct: int | None = None
    error: str | None = None


ConnectAndSyncFn = Callable[
    [BleScaleDriver, ScaleSecretStore, str, list[int] | None, str],
    Awaitable[ScaleSyncResult],
]
ScaleMqttPublisherFn = Callable[[str, int | None, dict[str, dict[str, Any]]], None]


async def _default_connect_and_sync(
    driver: BleScaleDriver,
    secret_store: ScaleSecretStore,
    device_mac: str,
    slots: list[int] | None,
    timezone_name: str,
    *,
    adapter: str | None = None,
    timeout_sec: float = 20.0,
) -> ScaleSyncResult:
    resolved_adapter = await resolve_ble_adapter(adapter)
    kwargs: dict[str, Any] = {"timeout": timeout_sec}
    if resolved_adapter is not None:
        kwargs["adapter"] = resolved_adapter
    async with BleakClient(device_mac, **kwargs) as client:
        transport = BleakScaleTransport(client)
        return await driver.sync(
            transport,
            secret_store,
            device_mac,
            slots=slots,
            timezone_name=timezone_name,
        )


class ScaleSyncScheduler:
    """Coordinates rate-limited, _ble_lock-serialized BLE scale syncs."""

    def __init__(
        self,
        *,
        repo: WatchRepository,
        ble_lock: asyncio.Lock,
        secret_store: ScaleSecretStore | None = None,
        secrets_dir: Path | None = None,
        adapter: str | None = None,
        connect_and_sync_fn: ConnectAndSyncFn | None = None,
        mqtt_publisher: ScaleMqttPublisherFn | None = None,
    ) -> None:
        self._repo = repo
        self._ble_lock = ble_lock
        self._secret_store = secret_store or ScaleSecretStore(secrets_dir or Path("data/secrets"))
        self._adapter = adapter
        self._connect_and_sync_fn = connect_and_sync_fn
        self._mqtt_publisher = mqtt_publisher

    @staticmethod
    def should_attempt_sync(
        settings: ScaleSyncSetting,
        *,
        now_utc: int,
        local_date: str,
        force: bool = False,
    ) -> tuple[bool, str | None]:
        """Evaluate cooldown, check interval, and daily attempt cap."""
        if force:
            return True, None
        if settings.cooldown_until_utc is not None and now_utc < settings.cooldown_until_utc:
            return False, "post_data_cooldown"
        if (
            settings.last_attempt_utc is not None
            and (now_utc - settings.last_attempt_utc) < settings.sync_interval_minutes * 60
        ):
            return False, "interval_not_elapsed"
        if (
            settings.attempts_today_date == local_date
            and settings.attempts_today_count >= settings.max_daily_attempts
        ):
            return False, "max_daily_attempts"
        return True, None

    async def _run_driver_sync_with_retry(
        self,
        driver: BleScaleDriver,
        device_mac: str,
        slots: list[int] | None,
        timezone_name: str,
    ) -> ScaleSyncResult:
        last_exc: Exception | None = None
        for attempt in range(2):
            try:
                if self._connect_and_sync_fn is not None:
                    return await self._connect_and_sync_fn(
                        driver, self._secret_store, device_mac, slots, timezone_name
                    )
                return await _default_connect_and_sync(
                    driver,
                    self._secret_store,
                    device_mac,
                    slots,
                    timezone_name,
                    adapter=self._adapter,
                )
            except Exception as exc:
                last_exc = exc
                if attempt == 0:
                    LOGGER.warning(
                        "Scale BLE sync attempt 1 failed for %s (%s); retrying once.",
                        device_mac,
                        exc,
                    )
                    await asyncio.sleep(0.5)
        assert last_exc is not None
        raise last_exc

    async def trigger_scale_sync(
        self,
        device_mac: str,
        *,
        force: bool = False,
        now_utc: int | None = None,
    ) -> ScaleSyncOutcome:
        ts = now_utc if now_utc is not None else int(time.time())
        today_str = dt.datetime.fromtimestamp(ts, tz=dt.UTC).date().isoformat()
        dev = self._repo.get_device(device_mac)
        if dev is None:
            return ScaleSyncOutcome(
                device_mac=device_mac,
                attempted=False,
                skipped_reason="unknown_device",
            )
        driver = get_scale_driver(dev.driver_id or "omron_krd703t_wlp")
        if driver is None:
            return ScaleSyncOutcome(
                device_mac=device_mac,
                attempted=False,
                skipped_reason="unknown_driver",
            )

        settings = self._repo.get_scale_sync_settings(device_mac)
        allowed, reason = self.should_attempt_sync(
            settings, now_utc=ts, local_date=today_str, force=force
        )
        if not allowed:
            return ScaleSyncOutcome(
                device_mac=device_mac,
                attempted=False,
                skipped_reason=reason,
            )

        mappings = self._repo.get_scale_slot_mappings(device_mac)
        mapped_slots = [m.slot_index for m in mappings if m.user_id is not None]
        if not mapped_slots:
            mapped_slots = [1, 2, 3, 4]

        default_user = self._repo.get_default_user()
        tz_name = default_user.timezone if default_user else "UTC"

        async with self._ble_lock:
            new_count = (
                (settings.attempts_today_count + 1)
                if settings.attempts_today_date == today_str
                else 1
            )
            self._repo.update_scale_sync_settings(
                device_mac,
                attempts_today_date=today_str,
                attempts_today_count=new_count,
                last_attempt_utc=ts,
                now_utc=ts,
            )
            try:
                result = await self._run_driver_sync_with_retry(
                    driver, device_mac, mapped_slots, tz_name
                )
            except Exception as exc:
                LOGGER.warning("Scale sync failed for %s: %s", device_mac, exc)
                return ScaleSyncOutcome(
                    device_mac=device_mac,
                    attempted=True,
                    error=str(exc),
                )

        ingest_stats = self._repo.ingest_scale_sync_result(result, now_utc=ts)
        inserted = ingest_stats["inserted"]
        if inserted > 0:
            cooldown_until = ts + settings.post_data_cooldown_minutes * 60
            self._repo.update_scale_sync_settings(
                device_mac,
                last_new_data_utc=ts,
                cooldown_until_utc=cooldown_until,
                now_utc=ts,
            )

        if self._mqtt_publisher is not None:
            profile_snapshots = self._build_profile_snapshots(mappings, result)
            try:
                self._mqtt_publisher(device_mac, result.battery_pct, profile_snapshots)
            except Exception:
                LOGGER.exception("Failed publishing scale MQTT update for %s", device_mac)

        return ScaleSyncOutcome(
            device_mac=device_mac,
            attempted=True,
            new_records=inserted,
            skipped_duplicate=ingest_stats["skipped_duplicate"],
            battery_pct=result.battery_pct,
        )

    def _build_profile_snapshots(
        self,
        mappings: list[Any],
        result: ScaleSyncResult,
    ) -> dict[str, dict[str, Any]]:
        snapshots: dict[str, dict[str, Any]] = {}
        users_by_id = {u.user_id: u for u in self._repo.list_users()}
        latest_by_slot: dict[int, Any] = {}
        for rec in result.records:
            prev = latest_by_slot.get(rec.slot_index)
            if prev is None or rec.measured_ts_utc > prev.measured_ts_utc:
                latest_by_slot[rec.slot_index] = rec
        for m in mappings:
            if m.user_id is None or m.slot_index not in latest_by_slot:
                continue
            user = users_by_id.get(m.user_id)
            if user is None:
                continue
            rec = latest_by_slot[m.slot_index]
            snapshots[user.slug] = {
                "weight": rec.weight_kg,
                "body_fat_pct": rec.body_fat_pct,
                "skeletal_muscle_pct": rec.skeletal_muscle_pct,
                "visceral_fat_level": rec.visceral_fat_level,
                "bmr_kcal": rec.bmr_kcal,
                "last_weigh_in": dt.datetime.fromtimestamp(
                    rec.measured_ts_utc, tz=dt.UTC
                ).isoformat(),
            }
        return snapshots

    async def sync_due_scales(self, *, now_utc: int | None = None) -> list[ScaleSyncOutcome]:
        scales = self._repo.list_scale_devices(include_archived=False)
        outcomes: list[ScaleSyncOutcome] = []
        for dev in scales:
            outcomes.append(
                await self.trigger_scale_sync(dev.device_mac, force=False, now_utc=now_utc)
            )
        return outcomes

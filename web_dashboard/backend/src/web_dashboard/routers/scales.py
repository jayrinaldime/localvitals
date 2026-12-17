"""/api/v1/scales endpoints for BLE smart scale management, settings, slots, and sync."""

from __future__ import annotations

import datetime as dt
from pathlib import Path
from typing import Any

from bleak import BleakClient
from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy import select

from core.ble.discovery import normalize_mac, resolve_ble_adapter
from core.ble.scales import ScaleSecretStore, get_scale_driver, match_scale_driver
from core.ble.scales.omron_wlp import BleakScaleTransport
from core.config import DEFAULT_BLE_ADAPTER
from core.db.models import BatteryReading
from core.db.repository import WatchRepository, compute_profile_sync_hash

router = APIRouter(prefix="/api/v1/scales", tags=["scales"])


def _get_repo(request: Request) -> WatchRepository:
    return request.app.state.repo  # type: ignore[no-any-return]


def _get_secrets_dir(request: Request) -> Path:
    db_path = getattr(request.app.state.settings, "db_path", None)
    if db_path is not None:
        return Path(db_path).parent / "secrets"
    return Path("data/secrets")


class ScaleScanRequest(BaseModel):
    timeout_sec: float = Field(default=10.0, ge=1.0, le=60.0)


class ScalePairRequest(BaseModel):
    mac: str = Field(min_length=11, max_length=64)
    name: str | None = Field(default=None, max_length=128)
    driver_id: str = Field(default="omron_krd703t_wlp", max_length=48)


class ScaleSettingsUpdateRequest(BaseModel):
    sync_interval_minutes: int | None = Field(default=None, ge=1, le=1440)
    post_data_cooldown_minutes: int | None = Field(default=None, ge=0, le=1440)
    max_daily_attempts: int | None = Field(default=None, ge=1, le=100)


class ScaleSlotUpdateItem(BaseModel):
    slot_index: int = Field(ge=1, le=4)
    user_id: int | None = None
    ignore_before_date: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")


class ScaleSlotsUpdateRequest(BaseModel):
    slots: list[ScaleSlotUpdateItem] = Field(default_factory=list)


async def _ble_scan_scales(timeout_sec: float) -> list[dict[str, Any]]:
    from bleak import BleakScanner

    resolved = await resolve_ble_adapter(DEFAULT_BLE_ADAPTER)
    kwargs: dict[str, Any] = {"timeout": timeout_sec, "return_adv": True}
    if resolved is not None:
        kwargs["adapter"] = resolved
    discovered = await BleakScanner.discover(**kwargs)
    items: list[dict[str, Any]] = []
    for dev, adv in discovered.values():  # type: ignore[union-attr]
        driver = match_scale_driver(
            dev.name or adv.local_name,
            dict(adv.manufacturer_data or {}),
            list(adv.service_uuids or []),
        )
        if driver is not None:
            items.append(
                {
                    "mac": dev.address,
                    "name": dev.name or adv.local_name or "Omron Smart Scale",
                    "rssi": adv.rssi,
                    "driver_id": driver.driver_id,
                    "display_name": driver.display_name,
                }
            )
    return items


async def _ble_pair_scale(
    mac: str,
    driver_id: str,
    secrets_dir: Path,
) -> None:
    driver = get_scale_driver(driver_id)
    if driver is None:
        raise ValueError(f"Unknown scale driver: {driver_id}")
    store = ScaleSecretStore(secrets_dir)
    resolved = await resolve_ble_adapter(DEFAULT_BLE_ADAPTER)
    kwargs: dict[str, Any] = {"timeout": 20.0}
    if resolved is not None:
        kwargs["adapter"] = resolved
    async with BleakClient(mac, **kwargs) as client:
        await driver.pair(BleakScaleTransport(client), store, mac)


async def _ble_sync_scale(
    mac: str,
    driver_id: str,
    secrets_dir: Path,
    timezone_name: str,
) -> Any:
    driver = get_scale_driver(driver_id)
    if driver is None:
        raise ValueError(f"Unknown scale driver: {driver_id}")
    store = ScaleSecretStore(secrets_dir)
    resolved = await resolve_ble_adapter(DEFAULT_BLE_ADAPTER)
    kwargs: dict[str, Any] = {"timeout": 20.0}
    if resolved is not None:
        kwargs["adapter"] = resolved
    async with BleakClient(mac, **kwargs) as client:
        return await driver.sync(
            BleakScaleTransport(client), store, mac, timezone_name=timezone_name
        )


async def _ble_inspect_scale(
    mac: str,
    driver_id: str,
    secrets_dir: Path,
) -> Any:
    driver = get_scale_driver(driver_id)
    if driver is None:
        raise ValueError(f"Unknown scale driver: {driver_id}")
    store = ScaleSecretStore(secrets_dir)
    resolved = await resolve_ble_adapter(DEFAULT_BLE_ADAPTER)
    kwargs: dict[str, Any] = {"timeout": 20.0}
    if resolved is not None:
        kwargs["adapter"] = resolved
    async with BleakClient(mac, **kwargs) as client:
        return await driver.inspect(BleakScaleTransport(client), store, mac, include_records=False)


def _serialize_scale(request: Request, dev: Any) -> dict[str, Any]:
    repo = _get_repo(request)
    mac = dev.device_mac
    settings = repo.get_scale_sync_settings(mac)
    mappings = repo.get_scale_slot_mappings(mac)
    users_by_id = {u.user_id: u for u in repo.list_users()}
    with request.app.state.session_factory() as sess:
        bat = sess.scalar(
            select(BatteryReading)
            .where(BatteryReading.device_mac == mac)
            .order_by(BatteryReading.recorded_ts_utc.desc())
            .limit(1)
        )
    slot_map_by_idx = {m.slot_index: m for m in mappings}
    slots_out: list[dict[str, Any]] = []
    for idx in range(1, 5):
        m = slot_map_by_idx.get(idx)
        user = users_by_id.get(m.user_id) if (m and m.user_id is not None) else None
        sync_status = "unmapped"
        if user is not None and m is not None:
            desired_hash = compute_profile_sync_hash(user.birth_date, user.sex, user.height_cm)
            sync_status = (
                "synced" if m.profile_synced_hash == desired_hash else "pending_scale_push"
            )
        slots_out.append(
            {
                "slot_index": idx,
                "user_id": m.user_id if m else None,
                "user_slug": user.slug if user else None,
                "user_display_name": user.display_name if user else None,
                "ignore_before_utc": m.ignore_before_utc if m else None,
                "profile_sync_status": sync_status,
                "profile_synced_utc": m.profile_synced_utc if m else None,
            }
        )
    return {
        "device_mac": mac,
        "name": dev.name or "Omron Smart Scale",
        "driver_id": dev.driver_id or "omron_krd703t_wlp",
        "firmware_rev": dev.firmware_rev,
        "hardware_rev": dev.hardware_rev,
        "last_seen_utc": dev.last_seen_utc,
        "last_sync_utc": settings.last_attempt_utc or dev.last_seen_utc,
        "attempts_today": settings.attempts_today_count,
        "cooldown_until_utc": settings.cooldown_until_utc,
        "battery_pct": bat.level_pct if bat else None,
        "battery_ts_utc": bat.recorded_ts_utc if bat else None,
        "settings": {
            "sync_interval_minutes": settings.sync_interval_minutes,
            "post_data_cooldown_minutes": settings.post_data_cooldown_minutes,
            "max_daily_attempts": settings.max_daily_attempts,
            "attempts_today_count": settings.attempts_today_count,
            "last_attempt_utc": settings.last_attempt_utc,
            "last_new_data_utc": settings.last_new_data_utc,
            "cooldown_until_utc": settings.cooldown_until_utc,
        },
        "slots": slots_out,
    }


@router.get("")
def list_scales(request: Request) -> dict[str, Any]:
    repo = _get_repo(request)
    devices = repo.list_scale_devices(include_archived=False)
    return {"scales": [_serialize_scale(request, d) for d in devices]}


@router.post("/scan")
async def scan_scales(body: ScaleScanRequest | None = None) -> dict[str, Any]:
    timeout = body.timeout_sec if body else 10.0
    try:
        items = await _ble_scan_scales(timeout)
        return {"items": items}
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"BLE scan failed: {exc}") from exc


@router.post("/pair", status_code=201)
async def pair_scale(request: Request, body: ScalePairRequest) -> dict[str, Any]:
    mac = normalize_mac(body.mac)
    try:
        await _ble_pair_scale(mac, body.driver_id, _get_secrets_dir(request))
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Scale pairing failed: {exc}") from exc
    repo = _get_repo(request)
    dev = repo.register_scale_device(mac, name=body.name, driver_id=body.driver_id)
    return _serialize_scale(request, dev)


@router.patch("/{mac}/settings")
def update_scale_settings(
    request: Request, mac: str, body: ScaleSettingsUpdateRequest
) -> dict[str, Any]:
    repo = _get_repo(request)
    norm = normalize_mac(mac)
    dev = repo.get_device(norm)
    if dev is None or dev.device_type != "ble_scale":
        raise HTTPException(status_code=404, detail=f"Smart scale '{norm}' not found")
    kwargs: dict[str, Any] = {}
    if body.sync_interval_minutes is not None:
        kwargs["sync_interval_minutes"] = body.sync_interval_minutes
    if body.post_data_cooldown_minutes is not None:
        kwargs["post_data_cooldown_minutes"] = body.post_data_cooldown_minutes
    if body.max_daily_attempts is not None:
        kwargs["max_daily_attempts"] = body.max_daily_attempts
    if kwargs:
        repo.update_scale_sync_settings(norm, **kwargs)
    return _serialize_scale(request, dev)


@router.put("/{mac}/slots")
def update_scale_slots(request: Request, mac: str, body: ScaleSlotsUpdateRequest) -> dict[str, Any]:
    repo = _get_repo(request)
    norm = normalize_mac(mac)
    dev = repo.get_device(norm)
    if dev is None or dev.device_type != "ble_scale":
        raise HTTPException(status_code=404, detail=f"Smart scale '{norm}' not found")
    for item in body.slots:
        watermark: int | None = None
        if item.ignore_before_date:
            watermark = int(
                dt.datetime.fromisoformat(item.ignore_before_date)
                .replace(tzinfo=dt.UTC)
                .timestamp()
            )
        repo.upsert_scale_slot_mapping(
            norm,
            item.slot_index,
            user_id=item.user_id,
            ignore_before_utc=watermark,
        )
    return _serialize_scale(request, dev)


@router.post("/{mac}/sync")
async def sync_scale_now(request: Request, mac: str) -> dict[str, Any]:
    repo = _get_repo(request)
    norm = normalize_mac(mac)
    dev = repo.get_device(norm)
    if dev is None or dev.device_type != "ble_scale":
        raise HTTPException(status_code=404, detail=f"Smart scale '{norm}' not found")
    default_user = repo.get_default_user()
    tz_name = default_user.timezone if default_user else "UTC"
    try:
        result = await _ble_sync_scale(
            norm,
            dev.driver_id or "omron_krd703t_wlp",
            _get_secrets_dir(request),
            tz_name,
        )
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Scale sync failed: {exc}") from exc
    stats = repo.ingest_scale_sync_result(result)
    return {
        "device_mac": norm,
        "battery_pct": result.battery_pct,
        "stats": stats,
        "scale": _serialize_scale(request, dev),
    }


@router.get("/{mac}/inspect")
async def inspect_scale(request: Request, mac: str) -> dict[str, Any]:
    repo = _get_repo(request)
    norm = normalize_mac(mac)
    dev = repo.get_device(norm)
    if dev is None or dev.device_type != "ble_scale":
        raise HTTPException(status_code=404, detail=f"Smart scale '{norm}' not found")
    try:
        info = await _ble_inspect_scale(
            norm, dev.driver_id or "omron_krd703t_wlp", _get_secrets_dir(request)
        )
        return info.model_dump()  # type: ignore[no-any-return]
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Scale inspect failed: {exc}") from exc

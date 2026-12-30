"""GET /api/v1/device/status and GET/PUT/DELETE /api/v1/device/config endpoints."""

from __future__ import annotations

import json
import subprocess
import sys
import time
from collections.abc import Callable
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request, Response
from sqlalchemy import select

from core.ble.discovery import normalize_mac
from core.ble.secret_store import DeviceSecretStore
from core.ble.zepp.constants import ZEPP_SECRET_PREFIX
from core.db.connection import get_sync_version_token
from core.db.models import DesiredDeviceConfig, Device, DeviceAlarm
from core.protocol.settings import (
    CONFIG_KEY_HR,
    CONFIG_KEY_HRV,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
)
from core.queries.device import (
    get_primary_device,
    list_device_alarms,
    list_user_assigned_devices,
    query_device_status,
    query_watch_config,
    resolve_device_config_schema,
    resolve_device_driver_id,
)
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import (
    AssignedDeviceSummary,
    DeviceActionResponse,
    DeviceAlarmDeleteResponse,
    DeviceAlarmItem,
    DeviceAlarmUpsertRequest,
    DeviceAuthKeyDeleteResponse,
    DeviceAuthKeyResponse,
    DeviceAuthKeyUpdateRequest,
    DeviceAuthKeyUpdateResponse,
    DeviceStatusResponse,
    SyncIntervalUpdateRequest,
    SyncIntervalUpdateResponse,
    WatchConfigDeleteResponse,
    WatchConfigResponse,
    WatchConfigUpdateRequest,
)
from web_dashboard.cache import SyncAwareCache
from web_dashboard.sync_runner import BleOperationService, parse_auth_key_hex

router = APIRouter(prefix="/api/v1/device", tags=["device"])
devices_router = APIRouter(prefix="/api/v1/devices", tags=["devices"])


@router.get("/status", response_model=DeviceStatusResponse)
def get_device_status(
    request: Request,
    days: Annotated[int, Query(ge=1, le=365)] = 30,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> DeviceStatusResponse:
    session_factory = request.app.state.session_factory
    cache: SyncAwareCache = request.app.state.cache
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        version = get_sync_version_token(session, user_id=uid)
        return cache.get_or_compute(
            version,
            f"device_status:{uid}:{device_mac}:{days}",
            lambda: query_device_status(session, days=days, user_id=uid, device_mac=device_mac),
        )


@router.get("/config", response_model=WatchConfigResponse)
def get_watch_config(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> WatchConfigResponse:
    """Return desired vs. actual watch sensor settings and sync status."""
    session_factory = request.app.state.session_factory
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        return query_watch_config(session, user_id=uid, device_mac=device_mac)


@router.put("/config", response_model=WatchConfigResponse)
def update_watch_config(
    request: Request,
    body: WatchConfigUpdateRequest,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> WatchConfigResponse:
    """Save desired watch sensor settings into the shared DB for sync_server reconciliation."""
    write_factory = request.app.state.write_session_factory
    now_utc = int(time.time())

    with write_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        device = get_primary_device(session, user_id=uid, device_mac=device_mac)
        if device is None:
            raise HTTPException(
                status_code=404,
                detail="No watch registered for this profile yet. Add a watch first.",
            )

        mac = device.device_mac
        updates: list[tuple[str, dict[str, object]]] = []
        if body.hr_continuous is not None:
            updates.append((CONFIG_KEY_HR, body.hr_continuous.model_dump()))
        if body.spo2_timed is not None:
            updates.append((CONFIG_KEY_SPO2, {"enabled": body.spo2_timed.enabled}))
        if body.stress_continuous is not None:
            updates.append((CONFIG_KEY_STRESS, {"enabled": body.stress_continuous.enabled}))
        if body.hrv_continuous is not None:
            updates.append((CONFIG_KEY_HRV, {"enabled": body.hrv_continuous.enabled}))

        if body.fields:
            schema = resolve_device_config_schema(device)
            schema_fields = {
                str(f["key"]): f
                for f in schema.get("fields", [])
                if isinstance(f, dict) and f.get("key")
            }
            for fkey, raw_val in body.fields.items():
                fdef = schema_fields.get(fkey)
                if fdef is None:
                    raise HTTPException(
                        status_code=422,
                        detail=f"Unsupported config field '{fkey}' for driver '{device.driver_id}'",
                    )
                ftype = fdef.get("type")
                if ftype == "bool":
                    if not isinstance(raw_val, bool):
                        raise HTTPException(
                            status_code=422,
                            detail=f"Config field '{fkey}' must be a boolean",
                        )
                    validated_val: object = raw_val
                elif ftype == "enum":
                    options = fdef.get("options", [])
                    if isinstance(raw_val, bool) or raw_val not in options:
                        raise HTTPException(
                            status_code=422,
                            detail=f"Config field '{fkey}' must be one of {options}",
                        )
                    validated_val = raw_val
                else:
                    validated_val = raw_val
                payload: dict[str, object] = {"value": validated_val}
                if "field_id" in fdef:
                    payload["field_id"] = fdef["field_id"]
                updates.append((fkey, payload))

        for config_key, payload_dict in updates:
            payload_json = json.dumps(payload_dict, sort_keys=True)
            existing = session.get(DesiredDeviceConfig, (mac, config_key))
            if existing is None:
                session.add(
                    DesiredDeviceConfig(
                        device_mac=mac,
                        config_key=config_key,
                        config_json=payload_json,
                        updated_utc=now_utc,
                        applied_utc=None,
                    )
                )
            else:
                existing.config_json = payload_json
                existing.updated_utc = now_utc
                existing.deleted_utc = None

        session.commit()
        return query_watch_config(session, user_id=uid, device_mac=mac)


@router.delete("/config", response_model=WatchConfigDeleteResponse)
def clear_desired_watch_config(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> WatchConfigDeleteResponse:
    """Clear all desired watch sensor settings so sync_server stops enforcing overrides."""
    write_factory = request.app.state.write_session_factory
    with write_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        device = get_primary_device(session, user_id=uid, device_mac=device_mac)
        if device is None:
            return WatchConfigDeleteResponse(device_mac=None, cleared_count=0)

        mac = device.device_mac
        now_utc = int(time.time())
        rows = list(
            session.execute(
                select(DesiredDeviceConfig).where(
                    DesiredDeviceConfig.device_mac == mac,
                    DesiredDeviceConfig.deleted_utc.is_(None),
                )
            ).scalars()
        )
        for r in rows:
            r.deleted_utc = now_utc
            r.updated_utc = now_utc
        session.commit()
        return WatchConfigDeleteResponse(device_mac=mac, cleared_count=len(rows))


DeviceActionRunner = Callable[[str], DeviceActionResponse]


def default_device_action_runner(action: str) -> DeviceActionResponse:
    """Invoke a one-shot `watchctl` device command (e.g. `find`) over host BLE."""
    if action != "find":
        raise HTTPException(status_code=400, detail=f"Unsupported device action: {action}")

    cmd = [
        sys.executable,
        "-u",
        "-c",
        "from cli.main import main; main()",
        "find",
    ]
    try:
        proc = subprocess.run(  # noqa: S603
            cmd,
            capture_output=True,
            text=True,
            timeout=45,
            check=False,
        )
    except subprocess.TimeoutExpired:
        return DeviceActionResponse(
            action=action,
            ok=False,
            message="Timed out waiting for BLE watch response.",
            exit_code=-1,
            output_lines=[],
        )
    except Exception as exc:
        return DeviceActionResponse(
            action=action,
            ok=False,
            message=str(exc),
            exit_code=-1,
            output_lines=[],
        )

    combined = "\n".join(part for part in (proc.stdout, proc.stderr) if part)
    lines = [line.strip() for line in combined.splitlines() if line.strip()]
    ok = proc.returncode == 0
    if ok:
        message = lines[-1] if lines else "Find device command sent."
    else:
        message = lines[-1] if lines else f"Command failed with exit code {proc.returncode}"
    return DeviceActionResponse(
        action=action,
        ok=ok,
        message=message,
        exit_code=proc.returncode,
        output_lines=lines[-20:],
    )


@router.post("/find", response_model=DeviceActionResponse)
async def trigger_find_device(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> DeviceActionResponse:
    """Trigger watch Find Device vibration routed via WearableDriverRegistry."""
    runner: DeviceActionRunner = request.app.state.device_action_runner
    if runner is not default_device_action_runner:
        return runner("find")

    target_mac: str | None = None
    target_name: str | None = None
    target_os_addr: str | None = None
    target_driver: str | None = None
    with request.app.state.session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        uid = resolved.user_id if resolved else None
        dev = get_primary_device(session, user_id=uid, device_mac=device_mac)
        if dev is not None:
            target_mac = dev.device_mac
            target_name = dev.name
            target_os_addr = dev.os_ble_address
            target_driver = resolve_device_driver_id(dev)

    if target_mac is None:
        return runner("find")

    ble_svc: BleOperationService = request.app.state.ble_service
    ok, message = await ble_svc.find_device(
        target_mac,
        device_name=target_name,
        os_address=target_os_addr,
        driver_id=target_driver,
    )
    return DeviceActionResponse(
        action="find",
        ok=ok,
        message=message,
        exit_code=0 if ok else 1,
        output_lines=[message] if message else [],
    )


# ------------------------------------------------------------------
# Driver-aware /api/v1/devices endpoints (sync cadence, auth key & alarms)
# ------------------------------------------------------------------


@devices_router.get("", response_model=list[AssignedDeviceSummary])
def list_devices(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> list[AssignedDeviceSummary]:
    """List assigned watches with driver_id, config_schema, authKey status, and sync interval."""
    session_factory = request.app.state.session_factory
    secret_store: DeviceSecretStore | None = getattr(request.app.state, "secret_store", None)
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        if resolved is None:
            return []
        return list_user_assigned_devices(session, resolved.user_id, secret_store=secret_store)


@devices_router.get("/{device_mac}/auth-key", response_model=DeviceAuthKeyResponse)
def get_device_auth_key(
    request: Request,
    response: Response,
    device_mac: str,
) -> DeviceAuthKeyResponse:
    """Return a saved 16-byte authKey hex string from DeviceSecretStore (for client key sync).

    Protected by the optional WATCH_API_TOKEN middleware when configured. Never served from SQLite.
    """
    response.headers["Cache-Control"] = "no-store"
    mac = normalize_mac(device_mac)
    with request.app.state.session_factory() as session:
        if session.get(Device, mac) is None:
            raise HTTPException(status_code=404, detail=f"Device '{mac}' not found")

    secret_store: DeviceSecretStore = request.app.state.secret_store
    key_bytes = secret_store.load_key(mac, prefix=ZEPP_SECRET_PREFIX)
    if key_bytes is None:
        return DeviceAuthKeyResponse(device_mac=mac, has_auth_key=False, auth_key=None)
    return DeviceAuthKeyResponse(device_mac=mac, has_auth_key=True, auth_key=key_bytes.hex())


@devices_router.put("/{device_mac}/auth-key", response_model=DeviceAuthKeyUpdateResponse)
async def update_device_auth_key(
    request: Request,
    device_mac: str,
    body: DeviceAuthKeyUpdateRequest,
) -> DeviceAuthKeyUpdateResponse:
    """Validate and save a write-only 16-byte authKey to DeviceSecretStore (chmod 600)."""
    mac = normalize_mac(device_mac)
    with request.app.state.session_factory() as session:
        device = session.get(Device, mac)
        if device is None:
            raise HTTPException(status_code=404, detail=f"Device '{mac}' not found")
        device_name = device.name
        os_address = device.os_ble_address

    try:
        key_bytes = parse_auth_key_hex(body.auth_key)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    verified = False
    if body.verify_ble:
        ble_svc: BleOperationService = request.app.state.ble_service
        ok, err = await ble_svc.verify_helio_auth_key(
            mac, key_bytes, device_name=device_name, os_address=os_address
        )
        if not ok:
            raise HTTPException(
                status_code=502,
                detail=f"Amazfit Helio Strap authKey verification failed: {err}",
            )
        verified = True

    secret_store: DeviceSecretStore = request.app.state.secret_store
    secret_store.save_key(mac, key_bytes, prefix=ZEPP_SECRET_PREFIX)
    return DeviceAuthKeyUpdateResponse(
        device_mac=mac,
        has_auth_key=True,
        verified=verified,
    )


@devices_router.delete("/{device_mac}/auth-key", response_model=DeviceAuthKeyDeleteResponse)
def delete_device_auth_key(
    request: Request,
    device_mac: str,
) -> DeviceAuthKeyDeleteResponse:
    """Remove a saved authKey file from DeviceSecretStore."""
    mac = normalize_mac(device_mac)
    secret_store: DeviceSecretStore = request.app.state.secret_store
    deleted = secret_store.delete_key(mac, prefix=ZEPP_SECRET_PREFIX)
    return DeviceAuthKeyDeleteResponse(
        device_mac=mac,
        has_auth_key=False,
        deleted=deleted,
    )


@devices_router.put("/{device_mac}/sync-interval", response_model=SyncIntervalUpdateResponse)
def update_device_sync_interval(
    request: Request,
    device_mac: str,
    body: SyncIntervalUpdateRequest,
) -> SyncIntervalUpdateResponse:
    """Update per-device automatic sync interval (minutes) used by sync_server."""
    mac = normalize_mac(device_mac)
    write_factory = request.app.state.write_session_factory
    with write_factory() as session:
        device = session.get(Device, mac)
        if device is None:
            raise HTTPException(status_code=404, detail=f"Device '{mac}' not found")
        device.sync_interval_minutes = body.sync_interval_minutes
        session.commit()
        return SyncIntervalUpdateResponse(
            device_mac=mac,
            sync_interval_minutes=device.sync_interval_minutes,
        )


@devices_router.get("/{device_mac}/alarms", response_model=list[DeviceAlarmItem])
def get_alarms(request: Request, device_mac: str) -> list[DeviceAlarmItem]:
    """List active vibration alarms for a device with desired-vs-actual status."""
    mac = normalize_mac(device_mac)
    session_factory = request.app.state.session_factory
    with session_factory() as session:
        if session.get(Device, mac) is None:
            raise HTTPException(status_code=404, detail=f"Device '{mac}' not found")
        return list_device_alarms(session, mac)


@devices_router.put("/{device_mac}/alarms", response_model=list[DeviceAlarmItem])
def upsert_alarm(
    request: Request,
    device_mac: str,
    body: DeviceAlarmUpsertRequest,
) -> list[DeviceAlarmItem]:
    """Add or update a desired vibration alarm slot for Mod 15 reconciliation on next sync."""
    mac = normalize_mac(device_mac)
    write_factory = request.app.state.write_session_factory
    now_utc = int(time.time())
    with write_factory() as session:
        if session.get(Device, mac) is None:
            raise HTTPException(status_code=404, detail=f"Device '{mac}' not found")

        slot = body.alarm_slot
        if slot is None:
            existing_rows = list(
                session.scalars(
                    select(DeviceAlarm).where(
                        DeviceAlarm.device_mac == mac,
                        DeviceAlarm.deleted_utc.is_(None),
                    )
                ).all()
            )
            used = {r.alarm_slot for r in existing_rows}
            free_slots = [i for i in range(10) if i not in used]
            if not free_slots:
                raise HTTPException(
                    status_code=409,
                    detail="Maximum of 10 active alarm slots reached for this device.",
                )
            slot = free_slots[0]

        desired_json = json.dumps(
            {
                "hour": body.hour,
                "minute": body.minute,
                "repeat_mask": body.repeat_mask,
                "enabled": body.enabled,
                "snooze": body.snooze,
                "title": body.title,
            },
            sort_keys=True,
        )
        row = session.get(DeviceAlarm, (mac, slot))
        if row is None:
            session.add(
                DeviceAlarm(
                    device_mac=mac,
                    alarm_slot=slot,
                    hour=body.hour,
                    minute=body.minute,
                    repeat_mask=body.repeat_mask,
                    enabled=1 if body.enabled else 0,
                    snooze=1 if body.snooze else 0,
                    title=body.title,
                    desired_state_json=desired_json,
                    applied_utc=None,
                    updated_utc=now_utc,
                    deleted_utc=None,
                )
            )
        else:
            row.desired_state_json = desired_json
            row.deleted_utc = None
            row.updated_utc = now_utc
        session.commit()
        return list_device_alarms(session, mac)


@devices_router.delete(
    "/{device_mac}/alarms/{alarm_slot}",
    response_model=DeviceAlarmDeleteResponse,
)
def delete_alarm(
    request: Request,
    device_mac: str,
    alarm_slot: int,
) -> DeviceAlarmDeleteResponse:
    """Soft-delete an alarm slot so the next BLE sync removes it from the strap (Mod 15)."""
    mac = normalize_mac(device_mac)
    write_factory = request.app.state.write_session_factory
    now_utc = int(time.time())
    with write_factory() as session:
        row = session.get(DeviceAlarm, (mac, alarm_slot))
        if row is None or row.deleted_utc is not None:
            raise HTTPException(
                status_code=404,
                detail=f"Alarm slot {alarm_slot} not found for device '{mac}'",
            )
        row.deleted_utc = now_utc
        row.updated_utc = now_utc
        session.commit()
        return DeviceAlarmDeleteResponse(device_mac=mac, alarm_slot=alarm_slot, deleted=True)

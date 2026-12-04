"""GET /api/v1/device/status and GET/PUT/DELETE /api/v1/device/config endpoints."""

from __future__ import annotations

import json
import subprocess
import sys
import time
from collections.abc import Callable
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request
from sqlalchemy import select

from core.db.connection import get_sync_version_token
from core.db.models import DesiredDeviceConfig
from core.protocol.settings import (
    CONFIG_KEY_HR,
    CONFIG_KEY_HRV,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
)
from core.queries.device import get_primary_device, query_device_status, query_watch_config
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import (
    DeviceActionResponse,
    DeviceStatusResponse,
    WatchConfigDeleteResponse,
    WatchConfigResponse,
    WatchConfigUpdateRequest,
)
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1/device", tags=["device"])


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
def trigger_find_device(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> DeviceActionResponse:
    """Trigger watch Find Device vibration (`0x50`) via the server's BLE adapter."""
    runner: DeviceActionRunner = request.app.state.device_action_runner
    return runner("find")

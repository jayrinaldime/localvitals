"""POST /api/v1/sync/trigger and GET /api/v1/sync/status endpoints."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request

from core.ble.discovery import normalize_mac
from core.db.models import Device
from core.queries.device import get_primary_device, resolve_device_driver_id
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import SyncJobStatus, SyncTriggerRequest
from web_dashboard.sync_runner import SyncJobManager

router = APIRouter(prefix="/api/v1/sync", tags=["sync"])


@router.get("/status", response_model=SyncJobStatus)
def get_sync_status(request: Request) -> SyncJobStatus:
    manager: SyncJobManager = request.app.state.sync_manager
    return manager.status()


@router.post("/trigger", response_model=SyncJobStatus)
def trigger_sync(
    request: Request,
    body: SyncTriggerRequest | None = None,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    device_mac: Annotated[str | None, Query(description="Specific watch MAC")] = None,
) -> SyncJobStatus:
    days = body.days if body is not None else None
    if days is not None and not (1 <= days <= 30):
        raise HTTPException(status_code=422, detail="days must be between 1 and 30")

    target_user = (body.user if body and body.user else None) or user
    target_mac = (body.device_mac if body and body.device_mac else None) or device_mac
    target_driver: str | None = None

    with request.app.state.session_factory() as session:
        if target_mac is None and target_user is not None:
            resolved = resolve_user_in_session(session, target_user)
            if resolved is not None:
                dev = get_primary_device(session, user_id=resolved.user_id)
                if dev is not None:
                    target_mac = dev.device_mac
                    target_driver = resolve_device_driver_id(dev)
        elif target_mac is not None:
            dev = session.get(Device, normalize_mac(target_mac))
            if dev is not None:
                target_driver = resolve_device_driver_id(dev)

    manager: SyncJobManager = request.app.state.sync_manager
    return manager.trigger(
        days=days,
        device_mac=target_mac,
        user_ref=target_user,
        driver_id=target_driver,
    )

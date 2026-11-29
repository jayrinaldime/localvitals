"""GET /api/v1/device/status endpoint."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Query, Request

from core.db.connection import get_sync_version_token
from core.queries.device import query_device_status
from core.queries.schemas import DeviceStatusResponse
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1/device", tags=["device"])


@router.get("/status", response_model=DeviceStatusResponse)
def get_device_status(
    request: Request,
    days: Annotated[int, Query(ge=1, le=365)] = 30,
) -> DeviceStatusResponse:
    session_factory = request.app.state.session_factory
    cache: SyncAwareCache = request.app.state.cache
    with session_factory() as session:
        version = get_sync_version_token(session)
        return cache.get_or_compute(
            version,
            f"device_status:{days}",
            lambda: query_device_status(session, days=days),
        )

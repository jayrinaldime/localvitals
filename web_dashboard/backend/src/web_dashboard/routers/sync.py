"""POST /api/v1/sync/trigger and GET /api/v1/sync/status endpoints."""

from __future__ import annotations

from fastapi import APIRouter, HTTPException, Request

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
) -> SyncJobStatus:
    days = body.days if body is not None else None
    if days is not None and not (1 <= days <= 30):
        raise HTTPException(status_code=422, detail="days must be between 1 and 30")
    manager: SyncJobManager = request.app.state.sync_manager
    return manager.trigger(days=days)

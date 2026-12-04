"""POST /api/v1/sync/mobile/push and GET /api/v1/sync/mobile/pull endpoints."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request

from core.db.repository import WatchRepository
from core.queries.merge import resolve_user_in_session
from core.sync.mobile import (
    MobileSyncPullResponse,
    MobileSyncPushRequest,
    MobileSyncPushResponse,
    apply_mobile_push,
    build_mobile_pull,
)

router = APIRouter(prefix="/api/v1/sync/mobile", tags=["mobile-sync"])


def _get_repo(request: Request) -> WatchRepository:
    return request.app.state.repo  # type: ignore[no-any-return]


@router.post("/push", response_model=MobileSyncPushResponse)
def mobile_push(
    request: Request,
    body: MobileSyncPushRequest,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> MobileSyncPushResponse:
    with request.app.state.session_factory() as sess:
        resolved = resolve_user_in_session(sess, user)
        if resolved is None:
            if user:
                raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
            raise HTTPException(status_code=404, detail="No user profile exists yet.")
        uid = resolved.user_id

    return apply_mobile_push(_get_repo(request), uid, body)


@router.get("/pull", response_model=MobileSyncPullResponse)
def mobile_pull(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
    since_utc: Annotated[int, Query(ge=0)] = 0,
    retention_days: Annotated[int, Query(ge=1, le=1095)] = 30,
    include_intraday: Annotated[bool, Query()] = True,
    cursor: Annotated[str | None, Query(pattern=r"^\d{4}-\d{2}-\d{2}$")] = None,
    page_days: Annotated[int | None, Query(ge=1, le=365)] = None,
    client_id: Annotated[str | None, Query(min_length=3, max_length=64)] = None,
    device_label: Annotated[str | None, Query(max_length=128)] = None,
    app_version: Annotated[str | None, Query(max_length=64)] = None,
) -> MobileSyncPullResponse:
    with request.app.state.session_factory() as sess:
        resolved = resolve_user_in_session(sess, user)
        if resolved is None:
            if user:
                raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
            raise HTTPException(status_code=404, detail="No user profile exists yet.")
        return build_mobile_pull(
            sess,
            resolved.user_id,
            since_utc=since_utc,
            retention_days=retention_days,
            include_intraday=include_intraday,
            cursor=cursor,
            page_days=page_days,
            write_repo=_get_repo(request) if client_id else None,
            client_id=client_id,
            device_label=device_label,
            app_version=app_version,
        )

"""GET /api/v1/meta and GET /api/v1/version endpoints (multi-user scoped)."""

from __future__ import annotations

import time
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request

from core.db.connection import get_sync_version_token
from core.queries.device import query_meta
from core.queries.merge import resolve_user_in_session
from core.queries.schemas import MetaResponse, VersionResponse
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1", tags=["meta"])


@router.get("/version", response_model=VersionResponse)
def get_version(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> VersionResponse:
    session_factory = request.app.state.session_factory
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        version = get_sync_version_token(session, user_id=uid)
    return VersionResponse(sync_version=version, server_utc=int(time.time()))


@router.get("/meta", response_model=MetaResponse)
def get_meta(
    request: Request,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> MetaResponse:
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
            f"meta:{uid}",
            lambda: query_meta(session, version, user_ref=uid),
        )

"""GET /api/v1/meta endpoint."""

from __future__ import annotations

from fastapi import APIRouter, Request

from core.db.connection import get_sync_version_token
from core.queries.device import query_meta
from core.queries.schemas import MetaResponse
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1", tags=["meta"])


@router.get("/meta", response_model=MetaResponse)
def get_meta(request: Request) -> MetaResponse:
    session_factory = request.app.state.session_factory
    cache: SyncAwareCache = request.app.state.cache
    with session_factory() as session:
        version = get_sync_version_token(session)
        return cache.get_or_compute(
            version,
            "meta",
            lambda: query_meta(session, version),
        )

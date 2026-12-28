"""FastAPI application factory, offline CSP middleware, and static SPA hosting."""

from __future__ import annotations

import hmac
from collections.abc import Awaitable, Callable
from pathlib import Path

from fastapi import FastAPI, HTTPException, Request, Response
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from core.ble.secret_store import DeviceSecretStore
from core.ble.wearables import WearableDriverRegistry
from core.db.connection import (
    build_app_write_engine,
    build_readonly_engine,
    build_readonly_session_factory,
    build_write_session_factory,
)
from core.db.repository import WatchRepository
from web_dashboard.cache import SyncAwareCache
from web_dashboard.config import VizSettings
from web_dashboard.routers import (
    analytics,
    body,
    dashboard,
    device,
    diet,
    meta,
    mobile_sync,
    notes,
    report,
    scales,
    sync,
    trends,
    users,
    workouts,
)
from web_dashboard.routers.device import default_device_action_runner
from web_dashboard.sync_runner import BleOperationService, SyncJobManager


def create_app(
    settings: VizSettings | None = None,
    *,
    db_path: Path | str | None = None,
    ensure_schema: bool = False,
) -> FastAPI:
    cfg = settings or VizSettings.from_env()
    engine = build_readonly_engine(
        db_path=db_path,
        db_url=cfg.db_url,
        ensure_schema=ensure_schema,
    )
    session_factory = build_readonly_session_factory(engine)
    write_engine = build_app_write_engine(db_path=db_path, db_url=cfg.db_url)
    write_session_factory = build_write_session_factory(write_engine)
    repo = WatchRepository(write_engine)
    cache = SyncAwareCache(max_entries=cfg.cache_max_entries)

    if db_path is not None and str(db_path) != ":memory:":
        data_root = Path(db_path).resolve().parent
        avatars_dir = data_root / "avatars"
        default_secrets_dir = data_root / "secrets"
    else:
        avatars_dir = Path("data/avatars").resolve()
        default_secrets_dir = Path("data/secrets").resolve()

    secrets_dir = cfg.ble_secrets_dir or default_secrets_dir
    secret_store = DeviceSecretStore(secrets_dir)
    wearable_registry = WearableDriverRegistry()

    app = FastAPI(
        title="LocalVitals Health API",
        version="2.0.0",
        docs_url="/api/docs",
        openapi_url="/api/openapi.json",
    )
    app.state.settings = cfg
    app.state.engine = engine
    app.state.session_factory = session_factory
    app.state.write_engine = write_engine
    app.state.write_session_factory = write_session_factory
    app.state.repo = repo
    app.state.avatars_dir = avatars_dir
    app.state.secret_store = secret_store
    app.state.wearable_registry = wearable_registry
    app.state.cache = cache
    app.state.sync_manager = SyncJobManager(
        db_url=cfg.db_url,
        secret_store=secret_store,
        registry=wearable_registry,
    )
    app.state.ble_service = BleOperationService(
        secret_store=secret_store,
        registry=wearable_registry,
    )
    app.state.device_action_runner = default_device_action_runner

    # Allow local Vite dev server during development only
    app.add_middleware(
        CORSMiddleware,
        allow_origins=[
            "http://127.0.0.1:5173",
            "http://localhost:5173",
            f"http://127.0.0.1:{cfg.port}",
            f"http://localhost:{cfg.port}",
        ],
        allow_methods=["GET", "POST", "PUT", "DELETE"],
        allow_headers=["*"],
    )

    @app.middleware("http")
    async def verify_optional_api_token(
        request: Request,
        call_next: Callable[[Request], Awaitable[Response]],
    ) -> Response:
        expected = cfg.api_token
        if expected and request.method != "OPTIONS" and request.url.path.startswith("/api/v1/"):
            auth_header = request.headers.get("authorization", "")
            scheme, _, supplied = auth_header.partition(" ")
            if scheme.lower() != "bearer" or not hmac.compare_digest(supplied.strip(), expected):
                return JSONResponse(
                    status_code=401,
                    content={"detail": "Invalid or missing API token"},
                    headers={"WWW-Authenticate": "Bearer"},
                )
        return await call_next(request)

    @app.middleware("http")
    async def add_offline_csp(
        request: Request,
        call_next: Callable[[Request], Awaitable[Response]],
    ) -> Response:
        response = await call_next(request)
        if not request.url.path.startswith("/api/docs"):
            response.headers["Content-Security-Policy"] = (
                "default-src 'self'; "
                "script-src 'self'; "
                "style-src 'self' 'unsafe-inline'; "
                "img-src 'self' data: blob:; "
                "font-src 'self' data:; "
                "connect-src 'self';"
            )
        return response

    app.include_router(meta.router)
    app.include_router(users.router)
    app.include_router(dashboard.router)
    app.include_router(dashboard.intraday_router)
    app.include_router(trends.router)
    app.include_router(device.router)
    app.include_router(device.devices_router)
    app.include_router(sync.router)
    app.include_router(mobile_sync.router)
    app.include_router(notes.router)
    app.include_router(body.router)
    app.include_router(scales.router)
    app.include_router(diet.router)
    app.include_router(workouts.router)
    app.include_router(report.router)
    app.include_router(analytics.router)

    dist_dir = cfg.frontend_dist
    assets_dir = dist_dir / "assets"
    index_file = dist_dir / "index.html"

    if assets_dir.is_dir():
        app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="assets")

    if index_file.is_file():

        @app.get("/{full_path:path}", include_in_schema=False)
        def serve_spa(full_path: str) -> FileResponse:
            if full_path.startswith("api/"):
                raise HTTPException(status_code=404, detail="API endpoint not found")
            candidate = (dist_dir / full_path).resolve()
            if (
                full_path
                and candidate.is_file()
                and str(candidate).startswith(str(dist_dir.resolve()))
            ):
                return FileResponse(candidate)
            return FileResponse(index_file)

    return app

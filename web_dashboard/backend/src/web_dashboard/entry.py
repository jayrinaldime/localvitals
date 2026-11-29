"""CLI entry point (`web-dashboard` / `watch-viz`) that launches the local visualization web app."""

from __future__ import annotations

import argparse
import os
from pathlib import Path

import uvicorn

from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(
        prog="web-dashboard",
        description="Launch the local-first Watch Health Visualization web app.",
    )
    parser.add_argument("--host", default="127.0.0.1", help="Bind host (default: 127.0.0.1)")
    parser.add_argument("--port", type=int, default=8765, help="Bind port (default: 8765)")
    parser.add_argument("--db-url", default=None, help="Override SQLAlchemy DB URL")
    parser.add_argument("--reload", action="store_true", help="Enable Uvicorn dev auto-reload")
    args = parser.parse_args(argv)

    if args.db_url:
        os.environ["WATCH_DB_URL"] = args.db_url
    os.environ["WATCH_VIZ_HOST"] = args.host
    os.environ["WATCH_VIZ_PORT"] = str(args.port)

    if args.reload:
        src_dir = str(Path(__file__).resolve().parents[1])
        uvicorn.run(
            "web_dashboard.main:create_app",
            factory=True,
            host=args.host,
            port=args.port,
            reload=True,
            reload_dirs=[src_dir],
        )
    else:
        settings = VizSettings.from_env()
        app = create_app(settings)
        uvicorn.run(app, host=args.host, port=args.port)

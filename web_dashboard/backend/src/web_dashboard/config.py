"""Configuration for the local-first Watch Health Visualization backend."""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

DASHBOARD_ROOT = Path(__file__).resolve().parents[3]
DEFAULT_FRONTEND_DIST = DASHBOARD_ROOT / "frontend" / "dist"


@dataclass(frozen=True)
class VizSettings:
    host: str = "127.0.0.1"
    port: int = 8765
    db_url: str | None = None
    api_token: str | None = None
    ble_secrets_dir: Path | None = None
    frontend_dist: Path = DEFAULT_FRONTEND_DIST
    cache_max_entries: int = 256
    default_step_goal: int = 8000
    default_sleep_target_min: int = 450
    default_max_hr: int = 190

    @classmethod
    def from_env(cls) -> VizSettings:
        raw_token = os.environ.get("WATCH_API_TOKEN", "").strip()
        raw_secrets_dir = os.environ.get("BLE_SECRETS_DIR", "").strip()
        return cls(
            host=os.environ.get("WATCH_VIZ_HOST", "127.0.0.1"),
            port=int(os.environ.get("WATCH_VIZ_PORT", "8765")),
            db_url=os.environ.get("WATCH_DB_URL"),
            api_token=raw_token or None,
            ble_secrets_dir=Path(raw_secrets_dir) if raw_secrets_dir else None,
            frontend_dist=Path(os.environ.get("WATCH_VIZ_DIST", str(DEFAULT_FRONTEND_DIST))),
        )

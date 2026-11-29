"""Default configuration constants and `.env` loader for the shared watch core library."""

from __future__ import annotations

import os
from pathlib import Path


def load_dotenv(env_path: Path | None = None) -> None:
    """Load KEY=VALUE pairs from `.env` into `os.environ` without overwriting existing vars."""
    candidates: list[Path] = []
    if env_path is not None:
        candidates.append(env_path)
    else:
        candidates.append(Path.cwd() / ".env")
        repo_root = Path(__file__).resolve().parents[3]
        if repo_root / ".env" not in candidates:
            candidates.append(repo_root / ".env")

    for path in candidates:
        if not path.is_file():
            continue
        for raw_line in path.read_text(encoding="utf-8").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            key = key.strip()
            value = value.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = value
        break


load_dotenv()

DEFAULT_DEVICE_NAME = os.environ.get("WATCH_NAME", "HK13_XXXX")
DEFAULT_DEVICE_MAC = os.environ.get("WATCH_MAC", "AA:BB:CC:DD:EE:FF")
DEFAULT_BLE_ADAPTER: str | None = os.environ.get("BLE_ADAPTER") or None
DEFAULT_DB_PATH = Path("data/watch_health.db")
DEFAULT_SCAN_TIMEOUT = 60.0
DEFAULT_RESPONSE_TIMEOUT = 10.0
DEFAULT_BIGDATA_TIMEOUT = 15.0
DEFAULT_LOOKBACK_DAYS: int | None = (
    None  # None = auto bridge to latest stored DB date / watch buffer
)
MAX_ACTIVITY_LOOKBACK_DAYS = 30
MAX_BIOMETRIC_LOOKBACK_DAYS = 7
DEFAULT_MAX_RETRIES = 3
LOW_BATTERY_THRESHOLD_PCT = 10

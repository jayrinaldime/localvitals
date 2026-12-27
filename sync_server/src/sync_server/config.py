"""Environment-driven Pydantic v2 configuration for watch_sync_server."""

from __future__ import annotations

import os
from pathlib import Path
from typing import Literal

from pydantic import BaseModel, Field

from core.config import DEFAULT_DB_PATH, DEFAULT_DEVICE_MAC, DEFAULT_DEVICE_NAME


def _env_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    if raw is None or not raw.strip():
        return default
    return int(raw.strip())


def _env_float(name: str, default: float) -> float:
    raw = os.environ.get(name)
    if raw is None or not raw.strip():
        return default
    return float(raw.strip())


def _env_str(name: str, default: str | None = None) -> str | None:
    raw = os.environ.get(name)
    if raw is None:
        return default
    stripped = raw.strip()
    return stripped if stripped else default


def _env_csv(name: str) -> list[str]:
    raw = os.environ.get(name)
    if raw is None or not raw.strip():
        return []
    return [item.strip() for item in raw.split(",") if item.strip()]


class SyncServerSettings(BaseModel):
    """Runtime settings for the HK13_XXXX home sync server."""

    # Watch & BLE settings
    ble_enabled: bool = Field(default=True)
    watch_name: str = Field(default=DEFAULT_DEVICE_NAME)
    watch_mac: str = Field(default=DEFAULT_DEVICE_MAC)
    watch_os_address: str | None = Field(default=None)
    ble_adapter: str | None = Field(default=None)
    scan_interval_sec: int = Field(default=600, ge=30)
    scan_timeout_sec: float = Field(default=18.0, ge=3.0, le=120.0)
    sync_interval_sec: int = Field(default=1800, ge=60)
    sync_connect_timeout_sec: float = Field(default=25.0, ge=5.0, le=120.0)
    vibrate_mode: Literal["notify", "find"] = Field(default="notify")
    vibrate_default_message: str = Field(default="Home Alert")

    # Database & maintenance settings
    db_path: Path = Field(default=DEFAULT_DB_PATH)
    db_url: str | None = Field(default=None)
    ble_secrets_dir: Path = Field(default=Path("data/secrets"))
    verify_interval_sec: int = Field(default=86400, ge=0)
    backup_dir: Path | None = Field(default=None)
    backup_keep_count: int = Field(default=7, ge=1)
    heartbeat_path: Path = Field(default=Path("/tmp/watch_sync_heartbeat"))  # noqa: S108

    # Derived sensor thresholds
    low_battery_pct: int = Field(default=10, ge=1, le=50)
    worn_max_age_min: int = Field(default=40, ge=5, le=240)
    sleep_recent_window_min: int = Field(default=45, ge=5, le=720)
    activity_recent_window_min: int = Field(default=45, ge=15, le=240)
    activity_step_threshold: int = Field(default=20, ge=1)

    # MQTT & Home Assistant settings
    mqtt_host: str = Field(default="127.0.0.1")
    mqtt_port: int = Field(default=1883, ge=1, le=65535)
    mqtt_username: str | None = Field(default=None)
    mqtt_password: str | None = Field(default=None)
    mqtt_use_tls: bool = Field(default=False)
    mqtt_client_id: str = Field(default="watch-sync-server-hk13")
    mqtt_base_topic: str = Field(default="watch/hk13_xxxx")
    ha_discovery_enabled: bool = Field(default=True)
    ha_discovery_prefix: str = Field(default="homeassistant")

    # LAN auto-discovery (mDNS / DNS-SD & optional UDP broadcast fallback)
    mdns_enabled: bool = Field(default=True)
    mdns_service_name: str = Field(default="LocalVitals")
    mdns_bind_ips: list[str] = Field(default_factory=list)
    lan_discovery_udp_port: int = Field(default=8766, ge=0, le=65535)
    web_dashboard_port: int = Field(default=8765, ge=1, le=65535)
    auth_required: bool = Field(default=False)

    # Logging
    log_level: str = Field(default="INFO")

    @property
    def device_slug(self) -> str:
        return self.watch_name.lower().replace("-", "_").replace(" ", "_")

    @classmethod
    def from_env(cls) -> SyncServerSettings:
        """Build settings from process environment variables."""
        db_path_raw = _env_str("WATCH_DB_PATH")
        resolved_db_path = Path(db_path_raw) if db_path_raw else DEFAULT_DB_PATH
        secrets_dir_raw = _env_str("BLE_SECRETS_DIR")
        resolved_secrets_dir = (
            Path(secrets_dir_raw) if secrets_dir_raw else resolved_db_path.parent / "secrets"
        )
        backup_dir_raw = _env_str("WATCH_BACKUP_DIR")
        heartbeat_raw = _env_str("WATCH_HEARTBEAT_PATH")
        vibrate_raw = (_env_str("WATCH_VIBRATE_MODE", "notify") or "notify").lower()
        vibrate_mode: Literal["notify", "find"] = "find" if vibrate_raw == "find" else "notify"

        return cls(
            watch_name=_env_str("WATCH_NAME", DEFAULT_DEVICE_NAME) or DEFAULT_DEVICE_NAME,
            watch_mac=_env_str("WATCH_MAC", DEFAULT_DEVICE_MAC) or DEFAULT_DEVICE_MAC,
            watch_os_address=_env_str("WATCH_OS_ADDRESS"),
            ble_enabled=_env_bool("BLE_ENABLED", True),
            ble_adapter=_env_str("BLE_ADAPTER"),
            scan_interval_sec=_env_int("SCAN_INTERVAL_SEC", 600),
            scan_timeout_sec=_env_float("SCAN_TIMEOUT_SEC", 18.0),
            sync_interval_sec=_env_int("SYNC_INTERVAL_SEC", 1800),
            sync_connect_timeout_sec=_env_float("SYNC_CONNECT_TIMEOUT_SEC", 25.0),
            vibrate_mode=vibrate_mode,
            vibrate_default_message=_env_str("WATCH_VIBRATE_MESSAGE", "Home Alert") or "Home Alert",
            db_path=resolved_db_path,
            db_url=_env_str("WATCH_DB_URL"),
            ble_secrets_dir=resolved_secrets_dir,
            verify_interval_sec=_env_int("VERIFY_INTERVAL_SEC", 86400),
            backup_dir=Path(backup_dir_raw) if backup_dir_raw else None,
            backup_keep_count=_env_int("WATCH_BACKUP_KEEP", 7),
            heartbeat_path=(
                Path(heartbeat_raw)
                if heartbeat_raw
                else Path("/tmp/watch_sync_heartbeat")  # noqa: S108
            ),
            low_battery_pct=_env_int("LOW_BATTERY_PCT", 10),
            worn_max_age_min=_env_int("WORN_MAX_AGE_MIN", 40),
            sleep_recent_window_min=_env_int("SLEEP_RECENT_WINDOW_MIN", 45),
            activity_recent_window_min=_env_int("ACTIVITY_RECENT_WINDOW_MIN", 45),
            activity_step_threshold=_env_int("ACTIVITY_STEP_THRESHOLD", 20),
            mqtt_host=_env_str("MQTT_HOST", "127.0.0.1") or "127.0.0.1",
            mqtt_port=_env_int("MQTT_PORT", 1883),
            mqtt_username=_env_str("MQTT_USERNAME"),
            mqtt_password=_env_str("MQTT_PASSWORD"),
            mqtt_use_tls=_env_bool("MQTT_USE_TLS", False),
            mqtt_client_id=_env_str("MQTT_CLIENT_ID", "watch-sync-server-hk13")
            or "watch-sync-server-hk13",
            mqtt_base_topic=(_env_str("MQTT_BASE_TOPIC", "watch/hk13_xxxx") or "watch/hk13_xxxx")
            .strip("/")
            .strip(),
            ha_discovery_enabled=_env_bool("HA_DISCOVERY_ENABLED", True),
            ha_discovery_prefix=(
                _env_str("HA_DISCOVERY_PREFIX", "homeassistant") or "homeassistant"
            )
            .strip("/")
            .strip(),
            mdns_enabled=_env_bool("MDNS_ENABLED", True),
            mdns_service_name=_env_str("MDNS_SERVICE_NAME", "LocalVitals") or "LocalVitals",
            mdns_bind_ips=_env_csv("MDNS_BIND_IPS"),
            lan_discovery_udp_port=_env_int("LAN_DISCOVERY_UDP_PORT", 8766),
            web_dashboard_port=_env_int("WATCH_VIZ_PORT", 8765),
            auth_required=bool(_env_str("WATCH_API_TOKEN")),
            log_level=(_env_str("LOG_LEVEL", "INFO") or "INFO").upper(),
        )

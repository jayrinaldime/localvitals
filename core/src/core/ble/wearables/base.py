"""Pluggable WearableDriverPort protocol for multi-wearable BLE drivers."""

from __future__ import annotations

from typing import Any, Protocol, runtime_checkable

from core.ble.discovery import PresenceResult
from core.ble.secret_store import DeviceSecretStore
from core.db.repository import WatchRepository
from core.sync.engine import SyncResult


@runtime_checkable
class WearableDriverPort(Protocol):
    """Port implemented by every wearable BLE driver (HK13, Amazfit Helio Strap, etc.)."""

    @property
    def driver_id(self) -> str:
        """Canonical driver identifier (e.g. 'qcwireless_hk13', 'zepp_helio_strap')."""
        ...

    async def scan_presence(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        scan_timeout: float = 18.0,
        adapter: str | None = None,
    ) -> PresenceResult:
        """Passively scan for this wearable without opening a GATT connection."""
        ...

    async def sync(
        self,
        repo: WatchRepository,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        lookback_days: int | None = None,
        domains: tuple[str, ...] | None = None,
        sync_clock: bool = True,
        secret_store: DeviceSecretStore | None = None,
    ) -> SyncResult:
        """Connect over GATT, pull telemetry into `repo`, reconcile configs, and disconnect."""
        ...

    async def find_device(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        secret_store: DeviceSecretStore | None = None,
    ) -> str:
        """Trigger Find Device vibration and return a human-readable detail message."""
        ...

    async def vibrate(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        message: str | None = None,
        mode: str | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
        secret_store: DeviceSecretStore | None = None,
    ) -> tuple[str, str]:
        """Trigger vibration and return `(mode_used, detail)`."""
        ...

    def config_schema(self) -> dict[str, Any]:
        """Return JSON-serializable schema of watch sensor configuration keys."""
        ...

"""BLE operations for passive presence detection, syncing, and watch vibration (multi-watch)."""

from __future__ import annotations

import time
from typing import Literal, Protocol

from pydantic import BaseModel

from core.ble.discovery import PresenceResult
from core.ble.secret_store import DeviceSecretStore
from core.ble.wearables import WearableDriverRegistry
from core.db.repository import WatchRepository
from core.protocol.notifications import (
    CMD_NOTIFICATION_PUSH,
    DEFAULT_NOTIFY_TYPE,
    build_notification_packets,
)
from core.sync.engine import SyncResult
from sync_server.config import SyncServerSettings

__all__ = [
    "BLEOperationsProtocol",
    "CMD_NOTIFICATION_PUSH",
    "CommandAck",
    "DEFAULT_NOTIFY_TYPE",
    "LiveBLEOperations",
    "PresenceResult",
    "build_notification_packets",
]


class CommandAck(BaseModel):
    """Result published back to MQTT after a Home Assistant -> Watch command."""

    command: Literal["find_device", "vibrate"]
    status: Literal["ok", "out_of_range", "error"]
    mode: str
    timestamp_utc: int
    detail: str = ""


class BLEOperationsProtocol(Protocol):
    """Abstract BLE operations interface for unit testing the daemon without hardware."""

    async def scan_presence(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        driver_id: str | None = None,
    ) -> PresenceResult: ...

    async def sync_watch(
        self,
        repo: WatchRepository,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
        driver_id: str | None = None,
    ) -> SyncResult: ...

    async def find_device(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck: ...

    async def vibrate(
        self,
        message: str | None = None,
        mode: Literal["notify", "find"] | None = None,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck: ...


class LiveBLEOperations:
    """Real BlueZ/CoreBluetooth implementation routed via WearableDriverRegistry."""

    def __init__(
        self,
        settings: SyncServerSettings,
        *,
        registry: WearableDriverRegistry | None = None,
        secret_store: DeviceSecretStore | None = None,
    ) -> None:
        self._settings = settings
        self._registry = registry if registry is not None else WearableDriverRegistry()
        self._secret_store = (
            secret_store
            if secret_store is not None
            else DeviceSecretStore(settings.ble_secrets_dir)
        )
        self._last_seen_addresses: dict[str, str] = {}
        if settings.watch_os_address:
            self._last_seen_addresses[settings.watch_mac] = settings.watch_os_address

    def _resolve_addresses(
        self, device_mac: str, os_address: str | None
    ) -> tuple[str | None, str | None]:
        cached = self._last_seen_addresses.get(device_mac)
        explicit_os = os_address or (
            self._settings.watch_os_address if device_mac == self._settings.watch_mac else None
        )
        return explicit_os, cached

    async def scan_presence(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        driver_id: str | None = None,
    ) -> PresenceResult:
        """Passively scan for a watch advertisement without opening a GATT connection."""
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        driver = self._registry.get(driver_id)
        result = await driver.scan_presence(
            device_mac=mac,
            device_name=name,
            scan_timeout=self._settings.scan_timeout_sec,
            adapter=self._settings.ble_adapter,
        )
        if result.address:
            self._last_seen_addresses[mac] = result.address
        return result

    async def sync_watch(
        self,
        repo: WatchRepository,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
        driver_id: str | None = None,
    ) -> SyncResult:
        """Connect over GATT via resolved wearable driver, run sync, and disconnect."""
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        explicit_os, cached = self._resolve_addresses(mac, os_address)
        driver = self._registry.get(driver_id)
        return await driver.sync(
            repo,
            device_mac=mac,
            device_name=name,
            os_address=explicit_os,
            cached_address=cached,
            user_id=user_id,
            assignment_id=assignment_id,
            adapter=self._settings.ble_adapter,
            connect_timeout=self._settings.sync_connect_timeout_sec,
            secret_store=self._secret_store,
        )

    async def find_device(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck:
        """Trigger Find Device vibration via resolved wearable driver."""
        now = int(time.time())
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        explicit_os, cached = self._resolve_addresses(mac, os_address)
        try:
            driver = self._registry.get(driver_id)
            detail = await driver.find_device(
                device_mac=mac,
                device_name=name,
                os_address=explicit_os,
                cached_address=cached,
                adapter=self._settings.ble_adapter,
                connect_timeout=self._settings.sync_connect_timeout_sec,
                secret_store=self._secret_store,
            )
            return CommandAck(
                command="find_device",
                status="ok",
                mode="find",
                timestamp_utc=now,
                detail=detail,
            )
        except RuntimeError as exc:
            status: Literal["out_of_range", "error"] = (
                "out_of_range" if "not found" in str(exc).lower() else "error"
            )
            return CommandAck(
                command="find_device",
                status=status,
                mode="find",
                timestamp_utc=now,
                detail=str(exc),
            )
        except Exception as exc:
            return CommandAck(
                command="find_device",
                status="error",
                mode="find",
                timestamp_utc=now,
                detail=str(exc),
            )

    async def vibrate(
        self,
        message: str | None = None,
        mode: Literal["notify", "find"] | None = None,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck:
        """Trigger watch vibration via resolved wearable driver."""
        now = int(time.time())
        chosen_mode: Literal["notify", "find"] = mode or self._settings.vibrate_mode
        text = message or self._settings.vibrate_default_message
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        explicit_os, cached = self._resolve_addresses(mac, os_address)
        try:
            driver = self._registry.get(driver_id)
            used_mode, detail = await driver.vibrate(
                device_mac=mac,
                device_name=name,
                os_address=explicit_os,
                cached_address=cached,
                message=text,
                mode=chosen_mode,
                adapter=self._settings.ble_adapter,
                connect_timeout=self._settings.sync_connect_timeout_sec,
                secret_store=self._secret_store,
            )
            return CommandAck(
                command="vibrate",
                status="ok",
                mode=used_mode,
                timestamp_utc=now,
                detail=detail,
            )
        except RuntimeError as exc:
            status: Literal["out_of_range", "error"] = (
                "out_of_range" if "not found" in str(exc).lower() else "error"
            )
            return CommandAck(
                command="vibrate",
                status=status,
                mode=chosen_mode,
                timestamp_utc=now,
                detail=str(exc),
            )
        except Exception as exc:
            return CommandAck(
                command="vibrate",
                status="error",
                mode=chosen_mode,
                timestamp_utc=now,
                detail=str(exc),
            )

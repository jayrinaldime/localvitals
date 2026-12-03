"""BLE operations for passive presence detection, syncing, and watch vibration (multi-watch)."""

from __future__ import annotations

import time
from typing import Literal, Protocol

from pydantic import BaseModel

from core.ble.discovery import PresenceResult
from core.ble.discovery import scan_presence as core_scan_presence
from core.ble.transport import WatchBLEClient
from core.db.repository import WatchRepository
from core.protocol.constants import CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD
from core.protocol.notifications import (
    CMD_NOTIFICATION_PUSH,
    DEFAULT_NOTIFY_TYPE,
    build_notification_packets,
)
from core.sync.engine import SyncEngine, SyncResult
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
    ) -> SyncResult: ...

    async def find_device(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> CommandAck: ...

    async def vibrate(
        self,
        message: str | None = None,
        mode: Literal["notify", "find"] | None = None,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> CommandAck: ...


class LiveBLEOperations:
    """Real BlueZ/CoreBluetooth implementation backed by `core.ble` & `SyncEngine`."""

    def __init__(self, settings: SyncServerSettings) -> None:
        self._settings = settings
        self._last_seen_addresses: dict[str, str] = {}
        if settings.watch_os_address:
            self._last_seen_addresses[settings.watch_mac] = settings.watch_os_address

    async def scan_presence(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
    ) -> PresenceResult:
        """Passively scan for a watch advertisement without opening a GATT connection."""
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        result = await core_scan_presence(
            target_name=name,
            target_mac=mac,
            scan_timeout=self._settings.scan_timeout_sec,
            adapter=self._settings.ble_adapter,
        )
        if result.address:
            self._last_seen_addresses[mac] = result.address
        return result

    def _build_client(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> WatchBLEClient:
        mac = device_mac or self._settings.watch_mac
        name = device_name or self._settings.watch_name
        cached = self._last_seen_addresses.get(mac)
        explicit_os = os_address or (
            self._settings.watch_os_address if mac == self._settings.watch_mac else None
        )
        return WatchBLEClient(
            device_name=name,
            device_mac=mac,
            os_address=explicit_os,
            cached_address=cached,
            adapter=self._settings.ble_adapter,
            scan_timeout=self._settings.sync_connect_timeout_sec,
        )

    async def sync_watch(
        self,
        repo: WatchRepository,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
    ) -> SyncResult:
        """Connect over GATT, run full incremental SyncEngine under user_id, and disconnect."""
        mac = device_mac or self._settings.watch_mac
        async with self._build_client(
            device_mac=mac, device_name=device_name, os_address=os_address
        ) as client:
            self._last_seen_addresses[mac] = client.address
            engine = SyncEngine(
                repo=repo,
                device_mac=mac,
                user_id=user_id,
                assignment_id=assignment_id,
            )
            return await engine.run_sync(client)

    async def find_device(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> CommandAck:
        """Trigger Find Device vibration (`0x50 [0x55, 0xAA]`)."""
        now = int(time.time())
        mac = device_mac or self._settings.watch_mac
        try:
            async with self._build_client(
                device_mac=mac, device_name=device_name, os_address=os_address
            ) as client:
                self._last_seen_addresses[mac] = client.address
                await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
            return CommandAck(
                command="find_device",
                status="ok",
                mode="find",
                timestamp_utc=now,
                detail="Find Device (0x50) vibration sent",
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
    ) -> CommandAck:
        """Trigger watch vibration via 0x72 notification (with 0x50 fallback) or direct 0x50."""
        now = int(time.time())
        chosen_mode: Literal["notify", "find"] = mode or self._settings.vibrate_mode
        text = message or self._settings.vibrate_default_message
        mac = device_mac or self._settings.watch_mac

        try:
            async with self._build_client(
                device_mac=mac, device_name=device_name, os_address=os_address
            ) as client:
                self._last_seen_addresses[mac] = client.address
                if chosen_mode == "notify":
                    try:
                        for payload in build_notification_packets(text):
                            await client.send_16b_fire_and_forget(CMD_NOTIFICATION_PUSH, payload)
                        return CommandAck(
                            command="vibrate",
                            status="ok",
                            mode="notify",
                            timestamp_utc=now,
                            detail="Notification vibration (0x72) sent",
                        )
                    except Exception:
                        await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
                        return CommandAck(
                            command="vibrate",
                            status="ok",
                            mode="find_fallback",
                            timestamp_utc=now,
                            detail="0x72 failed; fell back to Find Device (0x50) vibration",
                        )

                await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
                return CommandAck(
                    command="vibrate",
                    status="ok",
                    mode="find",
                    timestamp_utc=now,
                    detail="Find Device (0x50) vibration sent",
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

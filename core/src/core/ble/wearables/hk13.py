"""Zero-regression WearableDriverPort wrapper for QCWireless HK13_XXXX watches."""

from __future__ import annotations

from typing import Any

from core.ble.discovery import PresenceResult
from core.ble.discovery import scan_presence as core_scan_presence
from core.ble.secret_store import DeviceSecretStore
from core.ble.transport import WatchBLEClient
from core.config import DEFAULT_DEVICE_NAME
from core.db.repository import WatchRepository
from core.protocol.constants import CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD
from core.protocol.notifications import CMD_NOTIFICATION_PUSH, build_notification_packets
from core.sync.engine import ALL_SYNC_DOMAINS, SyncEngine, SyncResult

DRIVER_ID_QCWIRELESS_HK13 = "qcwireless_hk13"

HK13_CONFIG_SCHEMA: dict[str, Any] = {
    "driver_id": DRIVER_ID_QCWIRELESS_HK13,
    "fields": [
        {
            "key": "hr_continuous",
            "label": "Continuous Heart Rate",
            "type": "enum",
            "options": [0, 5, 10, 15, 30, 60],
            "unit": "min",
        },
        {
            "key": "spo2_auto",
            "label": "Auto Blood Oxygen (SpO2)",
            "type": "bool",
        },
        {
            "key": "stress_auto",
            "label": "Auto Stress Monitoring",
            "type": "bool",
        },
        {
            "key": "hrv_auto",
            "label": "Auto HRV Monitoring",
            "type": "bool",
        },
    ],
}


class QcWirelessHk13Driver:
    """Thin WearableDriverPort adapter delegating untouched to WatchBLEClient & SyncEngine."""

    def __init__(self) -> None:
        self._last_seen_addresses: dict[str, str] = {}

    @property
    def driver_id(self) -> str:
        return DRIVER_ID_QCWIRELESS_HK13

    def _build_client(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        os_address: str | None = None,
        cached_address: str | None = None,
        adapter: str | None = None,
        connect_timeout: float = 25.0,
    ) -> WatchBLEClient:
        resolved_cached = cached_address or self._last_seen_addresses.get(device_mac)
        return WatchBLEClient(
            device_name=device_name or DEFAULT_DEVICE_NAME,
            device_mac=device_mac,
            os_address=os_address,
            cached_address=resolved_cached,
            adapter=adapter,
            scan_timeout=connect_timeout,
        )

    async def scan_presence(
        self,
        *,
        device_mac: str,
        device_name: str | None = None,
        scan_timeout: float = 18.0,
        adapter: str | None = None,
    ) -> PresenceResult:
        result = await core_scan_presence(
            target_name=device_name or DEFAULT_DEVICE_NAME,
            target_mac=device_mac,
            scan_timeout=scan_timeout,
            adapter=adapter,
        )
        if result.address:
            self._last_seen_addresses[device_mac] = result.address
        return result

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
        _ = secret_store  # HK13 uses unencrypted GATT commands
        async with self._build_client(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=cached_address,
            adapter=adapter,
            connect_timeout=connect_timeout,
        ) as client:
            self._last_seen_addresses[device_mac] = client.address
            engine = SyncEngine(
                repo=repo,
                device_mac=device_mac,
                user_id=user_id,
                assignment_id=assignment_id,
            )
            _ = sync_clock
            return await engine.run_sync(
                client,
                lookback_days=lookback_days,
                domains=domains if domains is not None else ALL_SYNC_DOMAINS,
            )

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
        _ = secret_store
        async with self._build_client(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=cached_address,
            adapter=adapter,
            connect_timeout=connect_timeout,
        ) as client:
            self._last_seen_addresses[device_mac] = client.address
            await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
        return "Find Device (0x50) vibration sent"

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
        _ = secret_store
        chosen_mode = (mode or "notify").lower()
        text = message or "Home Alert"
        async with self._build_client(
            device_mac=device_mac,
            device_name=device_name,
            os_address=os_address,
            cached_address=cached_address,
            adapter=adapter,
            connect_timeout=connect_timeout,
        ) as client:
            self._last_seen_addresses[device_mac] = client.address
            if chosen_mode == "notify":
                try:
                    for payload in build_notification_packets(text):
                        await client.send_16b_fire_and_forget(CMD_NOTIFICATION_PUSH, payload)
                    return ("notify", "Notification vibration (0x72) sent")
                except Exception:
                    await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
                    return (
                        "find_fallback",
                        "0x72 failed; fell back to Find Device (0x50) vibration",
                    )

            await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
            return ("find", "Find Device (0x50) vibration sent")

    def config_schema(self) -> dict[str, Any]:
        return dict(HK13_CONFIG_SCHEMA)

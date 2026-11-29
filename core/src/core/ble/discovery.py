"""Multi-signal BLE discovery and passive presence scanning for HK13_XXXX."""

from __future__ import annotations

import asyncio
import time

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData
from pydantic import BaseModel


class PresenceResult(BaseModel):
    """Result of a passive BLE presence scan."""

    detected: bool
    rssi: int | None = None
    address: str | None = None
    checked_at_utc: int


def mac_to_bytes(mac: str) -> tuple[bytes, bytes]:
    cleaned = mac.replace(":", "").replace("-", "").strip()
    raw = bytes.fromhex(cleaned)
    return raw, raw[::-1]


def matches_watch(
    device: BLEDevice,
    adv: AdvertisementData,
    target_name: str,
    target_mac: str,
) -> bool:
    names = [n for n in (device.name, adv.local_name) if n]
    if target_name and any(target_name.lower() in n.lower() for n in names):
        return True
    if target_mac and device.address and device.address.lower() == target_mac.lower():
        return True
    if target_mac:
        mac_fwd, mac_rev = mac_to_bytes(target_mac)
        blobs = list(adv.manufacturer_data.values()) + list(adv.service_data.values())
        if any(mac_fwd in b or mac_rev in b for b in blobs):
            return True
    return False


async def discover_watch(
    target_name: str,
    target_mac: str,
    scan_timeout: float = 60.0,
) -> BLEDevice | None:
    """Continuously scan until the watch advertises or scan_timeout expires."""
    found_event = asyncio.Event()
    found_devices: list[BLEDevice] = []

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if found_event.is_set():
            return
        if matches_watch(device, adv, target_name, target_mac):
            found_devices.append(device)
            found_event.set()

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        await asyncio.wait_for(found_event.wait(), timeout=scan_timeout)
    except TimeoutError:
        pass
    finally:
        await scanner.stop()

    return found_devices[0] if found_devices else None


async def scan_presence(
    target_name: str,
    target_mac: str,
    scan_timeout: float = 18.0,
) -> PresenceResult:
    """Passively scan for the watch advertisement without opening a GATT connection."""
    found_event = asyncio.Event()
    best_rssi: list[int | None] = [None]
    found_address: list[str | None] = [None]

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if not matches_watch(device, adv, target_name, target_mac):
            return
        rssi = adv.rssi
        if best_rssi[0] is None or (rssi is not None and rssi > best_rssi[0]):
            best_rssi[0] = rssi
        found_address[0] = device.address
        found_event.set()

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        await asyncio.wait_for(found_event.wait(), timeout=scan_timeout)
    except TimeoutError:
        pass
    finally:
        await scanner.stop()

    return PresenceResult(
        detected=found_event.is_set(),
        rssi=best_rssi[0],
        address=found_address[0],
        checked_at_utc=int(time.time()),
    )

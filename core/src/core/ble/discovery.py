"""Multi-signal BLE discovery and passive presence scanning for HK13_XXXX."""

from __future__ import annotations

import asyncio
import logging
import re
import sys
import time
from pathlib import Path
from typing import Any

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData
from pydantic import BaseModel

LOGGER = logging.getLogger(__name__)
_MAC_RE = re.compile(r"^[0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}$")


def is_mac_address(value: str) -> bool:
    """Return True if value looks like a 6-byte Bluetooth MAC address."""
    return bool(_MAC_RE.match(value.strip()))


def normalize_mac(value: str) -> str:
    """Normalize a MAC address to uppercase colon-separated form."""
    return value.strip().replace("-", ":").upper()


def _find_adapter_in_bluez_objects(
    objects: dict[str, dict[str, dict[str, Any]]], target_mac: str
) -> str | None:
    """Find the BlueZ adapter name (e.g. 'hci0') matching target_mac from GetManagedObjects."""
    normalized = normalize_mac(target_mac)
    for path, interfaces in objects.items():
        adapter_props = interfaces.get("org.bluez.Adapter1")
        if not adapter_props:
            continue
        addr_prop = adapter_props.get("Address")
        addr_val = getattr(addr_prop, "value", addr_prop)
        if isinstance(addr_val, str) and normalize_mac(addr_val) == normalized:
            return path.rstrip("/").rsplit("/", 1)[-1]
    return None


async def _resolve_adapter_via_bluez_dbus(target_mac: str) -> str | None:
    """Query BlueZ D-Bus ObjectManager for the adapter matching target_mac."""
    from dbus_fast import BusType, Message, MessageType
    from dbus_fast.aio import MessageBus

    bus = await MessageBus(bus_type=BusType.SYSTEM).connect()
    try:
        reply = await bus.call(
            Message(
                destination="org.bluez",
                path="/",
                interface="org.freedesktop.DBus.ObjectManager",
                member="GetManagedObjects",
            )
        )
        if reply is None or reply.message_type == MessageType.ERROR:
            raise RuntimeError(f"BlueZ GetManagedObjects failed: {getattr(reply, 'body', reply)}")
        objects = reply.body[0] if reply.body else {}
        return _find_adapter_in_bluez_objects(objects, target_mac)
    finally:
        bus.disconnect()


def _resolve_adapter_via_sysfs(target_mac: str) -> str | None:
    """Fallback lookup via /sys/class/bluetooth/hci*/address if exposed by kernel."""
    normalized = normalize_mac(target_mac)
    bt_root = Path("/sys/class/bluetooth")
    if not bt_root.is_dir():
        return None
    for entry in sorted(bt_root.iterdir()):
        addr_file = entry / "address"
        if not addr_file.is_file():
            continue
        try:
            addr = addr_file.read_text(encoding="utf-8").strip()
        except OSError:
            continue
        if is_mac_address(addr) and normalize_mac(addr) == normalized:
            return entry.name
    return None


async def resolve_ble_adapter(adapter: str | None) -> str | None:
    """Resolve an optional BLE adapter spec ('hci0' or adapter MAC) to a BlueZ adapter name.

    On non-Linux platforms (e.g. macOS CoreBluetooth), returns None since Bleak does not
    select adapters by Linux HCI name.
    """
    if adapter is None:
        return None
    spec = adapter.strip()
    if not spec:
        return None
    if not sys.platform.startswith("linux"):
        return None
    if not is_mac_address(spec):
        return spec

    target_mac = normalize_mac(spec)
    resolved: str | None = None
    try:
        resolved = await _resolve_adapter_via_bluez_dbus(target_mac)
    except Exception as exc:
        LOGGER.warning("BlueZ D-Bus adapter lookup failed for %s: %s", target_mac, exc)

    if resolved is None:
        resolved = _resolve_adapter_via_sysfs(target_mac)

    if resolved is None:
        raise RuntimeError(
            f"BLE adapter with MAC '{target_mac}' was not found in BlueZ. "
            "Check `hciconfig` or `bluetoothctl list`."
        )

    LOGGER.info("Resolved BLE adapter MAC %s -> %s", target_mac, resolved)
    return resolved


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
    adapter: str | None = None,
) -> BLEDevice | None:
    """Continuously scan until the watch advertises or scan_timeout expires."""
    resolved_adapter = await resolve_ble_adapter(adapter)
    found_event = asyncio.Event()
    found_devices: list[BLEDevice] = []

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if found_event.is_set():
            return
        if matches_watch(device, adv, target_name, target_mac):
            found_devices.append(device)
            found_event.set()

    scanner_kwargs: dict[str, Any] = {"detection_callback": on_detect}
    if resolved_adapter is not None:
        scanner_kwargs["adapter"] = resolved_adapter

    scanner = BleakScanner(**scanner_kwargs)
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
    adapter: str | None = None,
) -> PresenceResult:
    """Passively scan for the watch advertisement without opening a GATT connection."""
    resolved_adapter = await resolve_ble_adapter(adapter)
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

    scanner_kwargs: dict[str, Any] = {"detection_callback": on_detect}
    if resolved_adapter is not None:
        scanner_kwargs["adapter"] = resolved_adapter

    scanner = BleakScanner(**scanner_kwargs)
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


class DiscoveredWatch(BaseModel):
    """Nearby BLE device discovered during an interactive scan."""

    device_mac: str
    os_address: str
    name: str | None = None
    rssi: int | None = None
    is_likely_watch: bool = False
    driver_id: str = "qcwireless_hk13"


_WATCH_SERVICE_HINTS = (
    "6e40fff0-b5a3-f393-e0a9-e50e24dcca9e",
    "de5bf728-d711-4e47-af26-65e3012a5dc7",
    "0000fee7-0000-1000-8000-00805f9b34fb",
)
_ZEPP_SERVICE_UUID_PREFIX = "0000fee0"
_ZEPP_NAME_HINTS = ("amazfit helio strap", "stuttgart")
_WATCH_NAME_PREFIXES = ("hk", "r0", "p8", "p2", "p7", "qc", "colmi", "watch", "ring")


def classify_watch_driver(name: str | None, service_uuids: set[str] | frozenset[str]) -> str:
    """Classify a scanned BLE advertisement as `zepp_helio_strap` or `qcwireless_hk13`."""
    lower_name = (name or "").strip().lower()
    if any(hint in lower_name for hint in _ZEPP_NAME_HINTS):
        return "zepp_helio_strap"
    if any(u.lower().startswith(_ZEPP_SERVICE_UUID_PREFIX) for u in service_uuids):
        return "zepp_helio_strap"
    return "qcwireless_hk13"


def _extract_mac_from_adv(device: BLEDevice, adv: AdvertisementData) -> str:
    if is_mac_address(device.address):
        return normalize_mac(device.address)
    # On macOS CoreBluetooth, device.address is a UUID; check manufacturer data for a 6-byte MAC
    for payload in adv.manufacturer_data.values():
        if len(payload) >= 6:
            candidate = ":".join(f"{b:02X}" for b in payload[-6:])
            if is_mac_address(candidate):
                return candidate
    return device.address


async def scan_nearby_watches(
    scan_timeout: float = 10.0,
    adapter: str | None = None,
) -> list[DiscoveredWatch]:
    """Scan nearby BLE advertisements and return discovered devices sorted by relevance & RSSI."""
    resolved_adapter = await resolve_ble_adapter(adapter)
    seen: dict[str, DiscoveredWatch] = {}

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        name = (adv.local_name or device.name or "").strip() or None
        svc_uuids = {u.lower() for u in (adv.service_uuids or [])}
        driver_id = classify_watch_driver(name, svc_uuids)
        likely = (
            driver_id == "zepp_helio_strap"
            or bool(svc_uuids.intersection(_WATCH_SERVICE_HINTS))
            or (name is not None and name.lower().startswith(_WATCH_NAME_PREFIXES))
        )
        if not name and not likely:
            return
        mac = _extract_mac_from_adv(device, adv)
        prev = seen.get(mac)
        rssi = adv.rssi
        if prev is None or (rssi is not None and (prev.rssi is None or rssi > prev.rssi)):
            seen[mac] = DiscoveredWatch(
                device_mac=mac,
                os_address=device.address,
                name=name or (prev.name if prev else None),
                rssi=rssi,
                is_likely_watch=likely or (prev.is_likely_watch if prev else False),
                driver_id=(
                    driver_id
                    if driver_id == "zepp_helio_strap"
                    else (prev.driver_id if prev else driver_id)
                ),
            )

    scanner_kwargs: dict[str, Any] = {"detection_callback": on_detect}
    if resolved_adapter is not None:
        scanner_kwargs["adapter"] = resolved_adapter

    scanner = BleakScanner(**scanner_kwargs)
    await scanner.start()
    try:
        await asyncio.sleep(max(1.0, scan_timeout))
    finally:
        await scanner.stop()

    return sorted(
        seen.values(),
        key=lambda d: (not d.is_likely_watch, -(d.rssi if d.rssi is not None else -999)),
    )

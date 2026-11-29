#!/usr/bin/env python3
"""Detect whether the HK13_XXXX (AA:BB:CC:DD:EE:FF) watch is broadcasting over BLE.

Notes on macOS:
    macOS CoreBluetooth masks the peripheral's real Bluetooth MAC address with an
    ephemeral per-host UUID in `device.address`. This script therefore checks:
      1. Device / advertised local name (e.g. `HK13_XXXX`)
      2. `device.address` (real MAC on Linux/Windows)
      3. Raw MAC bytes (normal and reversed) inside Manufacturer Data / Service Data
         (many QCWireless/Oudmon watches embed their MAC in Manufacturer Data)
      4. Known QWatch Pro GATT Service UUIDs (`6e40fff0-...`, `de5bf728-...`)
"""

from __future__ import annotations

import argparse
import asyncio
import sys
import time
from typing import Iterable

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

DEFAULT_NAME = "HK13_XXXX"
DEFAULT_MAC = "AA:BB:CC:DD:EE:FF"
QWATCH_SERVICE_UUIDS = {
    "6e40fff0-b5a3-f393-e0a9-e50e24dcca9e",
    "de5bf728-d711-4e47-af26-65e3012a5dc7",
}


def mac_to_bytes(mac: str) -> tuple[bytes, bytes]:
    cleaned = mac.replace(":", "").replace("-", "").strip()
    raw = bytes.fromhex(cleaned)
    return raw, raw[::-1]


def find_mac_in_bytes(blobs: Iterable[bytes], mac_fwd: bytes, mac_rev: bytes) -> str | None:
    for blob in blobs:
        if mac_fwd in blob:
            return "manufacturer/service data (normal byte order)"
        if mac_rev in blob:
            return "manufacturer/service data (reversed byte order)"
    return None


def match_reasons(
    device: BLEDevice,
    adv: AdvertisementData,
    target_name: str,
    target_mac: str,
    mac_fwd: bytes,
    mac_rev: bytes,
) -> list[str]:
    reasons: list[str] = []
    names = {n for n in (device.name, adv.local_name) if n}

    if target_name:
        tn = target_name.lower()
        for n in names:
            if tn in n.lower():
                reasons.append(f"name='{n}'")
                break

    if target_mac and device.address:
        if device.address.lower() == target_mac.lower():
            reasons.append(f"address='{device.address}'")

    payload_blobs = list(adv.manufacturer_data.values()) + list(adv.service_data.values())
    embedded = find_mac_in_bytes(payload_blobs, mac_fwd, mac_rev)
    if embedded:
        reasons.append(f"embedded MAC in {embedded}")

    adv_uuids = {u.lower() for u in (adv.service_uuids or [])}
    matched_uuids = adv_uuids & QWATCH_SERVICE_UUIDS
    if matched_uuids and reasons:
        reasons.append(f"service_uuids={sorted(matched_uuids)}")

    return reasons


def format_mfg_data(mfg: dict[int, bytes]) -> str:
    if not mfg:
        return "none"
    return ", ".join(f"0x{cid:04X}:{data.hex()}" for cid, data in mfg.items())


async def scan_once(
    target_name: str,
    target_mac: str,
    timeout: float,
    show_all: bool,
    exit_on_first: bool = True,
) -> bool:
    mac_fwd, mac_rev = mac_to_bytes(target_mac)
    found: dict[str, tuple[BLEDevice, AdvertisementData, list[str]]] = {}
    found_event = asyncio.Event()

    def print_match(device: BLEDevice, adv: AdvertisementData, reasons: list[str]) -> None:
        ts = time.strftime("%H:%M:%S")
        name = adv.local_name or device.name or "<unnamed>"
        print(f"[{ts}] DETECTED BROADCASTING!", flush=True)
        print(f"  Matched by       : {', '.join(reasons)}", flush=True)
        print(f"  Advertised Name  : {name}", flush=True)
        print(f"  OS BLE Address   : {device.address}", flush=True)
        print(f"  RSSI             : {adv.rssi} dBm", flush=True)
        print(f"  Service UUIDs    : {adv.service_uuids or 'none'}", flush=True)
        print(f"  Manufacturer Data: {format_mfg_data(adv.manufacturer_data)}", flush=True)
        if adv.service_data:
            sdata = ", ".join(f"{k}:{v.hex()}" for k, v in adv.service_data.items())
            print(f"  Service Data     : {sdata}", flush=True)

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        reasons = match_reasons(device, adv, target_name, target_mac, mac_fwd, mac_rev)
        if show_all and not reasons:
            name = adv.local_name or device.name or "<unnamed>"
            print(
                f"  [other] addr={device.address} name={name!r} rssi={adv.rssi} "
                f"mfg={format_mfg_data(adv.manufacturer_data)}",
                flush=True,
            )
        if reasons:
            is_new = device.address not in found
            found[device.address] = (device, adv, reasons)
            if is_new:
                print_match(device, adv, reasons)
                if exit_on_first:
                    found_event.set()

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        if exit_on_first:
            try:
                await asyncio.wait_for(found_event.wait(), timeout=timeout)
            except asyncio.TimeoutError:
                pass
        else:
            await asyncio.sleep(timeout)
    finally:
        await scanner.stop()

    if not found:
        ts = time.strftime("%H:%M:%S")
        print(
            f"[{ts}] NOT DETECTED: '{target_name}' ({target_mac}) did not broadcast "
            f"during the {timeout:.1f}s scan.",
            flush=True,
        )
        return False

    return True


async def run(args: argparse.Namespace) -> int:
    print(
        f"Scanning for BLE broadcasts from name='{args.name}' / mac='{args.mac}' "
        f"(timeout={args.timeout}s, watch={args.watch})..."
    )
    if args.watch:
        try:
            while True:
                await scan_once(args.name, args.mac, args.timeout, args.all)
                await asyncio.sleep(args.interval)
        except KeyboardInterrupt:
            print("\nStopped.")
            return 0
    else:
        detected = await scan_once(args.name, args.mac, args.timeout, args.all)
        return 0 if detected else 1


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Detect if the HK13_XXXX watch is actively broadcasting over BLE."
    )
    parser.add_argument(
        "--name", default=DEFAULT_NAME, help=f"Target BLE name (default: {DEFAULT_NAME})"
    )
    parser.add_argument(
        "--mac", default=DEFAULT_MAC, help=f"Target BLE MAC (default: {DEFAULT_MAC})"
    )
    parser.add_argument(
        "--timeout", type=float, default=8.0, help="Scan duration in seconds (default: 8.0)"
    )
    parser.add_argument("--watch", action="store_true", help="Continuously repeat scans")
    parser.add_argument(
        "--interval",
        type=float,
        default=2.0,
        help="Pause between scans in --watch mode (default: 2.0)",
    )
    parser.add_argument(
        "--all", action="store_true", help="Also print all other nearby BLE devices"
    )
    args = parser.parse_args()

    try:
        exit_code = asyncio.run(run(args))
    except Exception as exc:
        print(f"BLE scan error: {exc}", file=sys.stderr)
        sys.exit(2)
    sys.exit(exit_code)


if __name__ == "__main__":
    main()

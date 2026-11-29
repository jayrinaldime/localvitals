#!/usr/bin/env python3
"""Connect to HK13_XXXX and trigger Find Device (vibrate watch) via cmd 0x50.

Protocol reference: docs/bluetooth_spec.md (x8/m.java, V6/g.java)
  - Service UUID : 6e40fff0-b5a3-f393-e0a9-e50e24dcca9e
  - Write UUID   : 6e400002-b5a3-f393-e0a9-e50e24dcca9e
  - Request (16B): 50 55 AA 00 00 00 00 00 00 00 00 00 00 00 00 4F
  - Behavior     : Fire-and-forget; watch vibrates and stops automatically.
"""

from __future__ import annotations

import argparse
import asyncio
import sys

from bleak import BleakClient, BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

DEFAULT_NAME = "HK13_XXXX"
DEFAULT_MAC = "AA:BB:CC:DD:EE:FF"

UART_WRITE_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"

CMD_FIND_DEVICE = 0x50
FIND_DEVICE_PAYLOAD = bytes([0x55, 0xAA])


def build_16b_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    buf = bytearray(16)
    buf[0] = cmd_id & 0xFF
    buf[1 : 1 + len(payload)] = payload[:14]
    buf[15] = sum(buf[:15]) & 0xFF
    return bytes(buf)


async def find_watch(target_name: str, target_mac: str, scan_timeout: float) -> BLEDevice | None:
    mac_raw = bytes.fromhex(target_mac.replace(":", "").replace("-", "").strip())
    mac_rev = mac_raw[::-1]
    found_event = asyncio.Event()
    found_device: list[BLEDevice] = []

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if found_event.is_set():
            return
        names = [n for n in (device.name, adv.local_name) if n]
        name_match = any(target_name.lower() in n.lower() for n in names) if target_name else False
        addr_match = bool(
            device.address and target_mac and device.address.lower() == target_mac.lower()
        )
        blobs = list(adv.manufacturer_data.values()) + list(adv.service_data.values())
        mfg_match = any(mac_raw in b or mac_rev in b for b in blobs)

        if name_match or addr_match or mfg_match:
            found_device.append(device)
            found_event.set()

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        await asyncio.wait_for(found_event.wait(), timeout=scan_timeout)
    except asyncio.TimeoutError:
        pass
    finally:
        await scanner.stop()

    return found_device[0] if found_device else None


async def trigger_find_device(target: BLEDevice | str) -> None:
    cmd = build_16b_cmd(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
    async with BleakClient(target) as client:
        print(f"Connected to {client.address}")
        print(f"Sending Find Device (0x50): {cmd.hex(' ')}")
        await client.write_gatt_char(UART_WRITE_UUID, cmd, response=True)
        # Brief pause so the GATT write settles before disconnecting
        await asyncio.sleep(0.5)
    print("Find Device command sent — watch should vibrate and auto-stop.")


async def run(args: argparse.Namespace) -> int:
    target: BLEDevice | str
    if args.address:
        target = args.address
        print(f"Connecting directly to {target}...")
    else:
        print(
            f"Scanning for '{args.name}' / {args.mac} (up to {args.scan_timeout:.0f}s)...\n"
            f"  (Tip: make sure the watch is disconnected from your phone so it advertises.)"
        )
        device = await find_watch(args.name, args.mac, args.scan_timeout)
        if device is None:
            print(
                f"Watch '{args.name}' ({args.mac}) not found within {args.scan_timeout:.0f}s.",
                file=sys.stderr,
            )
            return 1
        print(f"Found watch: name={device.name!r}, address={device.address}")
        target = device

    await trigger_find_device(target)
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Connect to HK13_XXXX over BLE and trigger Find Device vibration (cmd 0x50)."
    )
    parser.add_argument(
        "--name", default=DEFAULT_NAME, help=f"Target BLE name (default: {DEFAULT_NAME})"
    )
    parser.add_argument(
        "--mac", default=DEFAULT_MAC, help=f"Target BLE MAC (default: {DEFAULT_MAC})"
    )
    parser.add_argument(
        "--address",
        default=None,
        help="Optional OS BLE address/UUID to connect directly without scanning",
    )
    parser.add_argument(
        "--scan-timeout", type=float, default=60.0, help="Scan timeout in seconds (default: 60)"
    )
    args = parser.parse_args()

    try:
        sys.exit(asyncio.run(run(args)))
    except KeyboardInterrupt:
        print("\nCancelled.")
        sys.exit(130)
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()

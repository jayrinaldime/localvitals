#!/usr/bin/env python3
"""Connect to HK13_XXXX (QWatch Pro BLE protocol) and read battery level & charging state.

Protocol reference: docs/bluetooth_spec.md (cmd 0x03, parsed in X6/C0387d.java)
  - Service UUID : 6e40fff0-b5a3-f393-e0a9-e50e24dcca9e
  - Write UUID   : 6e400002-b5a3-f393-e0a9-e50e24dcca9e
  - Notify UUID  : 6e400003-b5a3-f393-e0a9-e50e24dcca9e
  - Request (16B): 03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 03
  - Response(16B): data[0] & 0x7F == 0x03, data[1] = level (0-100), data[2] = charging (1/0)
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

UART_SERVICE_UUID = "6e40fff0-b5a3-f393-e0a9-e50e24dcca9e"
UART_WRITE_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
UART_NOTIFY_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
DIS_FW_REV_UUID = "00002a26-0000-1000-8000-00805f9b34fb"
DIS_HW_REV_UUID = "00002a27-0000-1000-8000-00805f9b34fb"

CMD_BATTERY = 0x03


def build_16b_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    buf = bytearray(16)
    buf[0] = cmd_id & 0xFF
    buf[1 : 1 + len(payload)] = payload[:14]
    buf[15] = sum(buf[:15]) & 0xFF
    return bytes(buf)


def verify_16b_packet(data: bytes) -> bool:
    return len(data) == 16 and (sum(data[:15]) & 0xFF) == data[15]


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


async def query_battery(
    target: BLEDevice | str,
    response_timeout: float,
    read_info: bool,
) -> tuple[int, bool]:
    result_future: asyncio.Future[tuple[int, bool]] = asyncio.get_running_loop().create_future()

    def on_notify(_sender: int, raw: bytearray) -> None:
        data = bytes(raw)
        if not verify_16b_packet(data):
            return
        cmd_id = data[0] & 0x7F
        err_flag = data[0] & 0x80
        if cmd_id != CMD_BATTERY:
            return
        if result_future.done():
            return
        if err_flag:
            result_future.set_exception(
                RuntimeError(f"Watch returned error for 0x03: {data.hex(' ')}")
            )
            return
        level = data[1]
        charging = data[2] == 1
        result_future.set_result((level, charging))

    async with BleakClient(target) as client:
        print(f"Connected to {client.address}")

        if read_info:
            for label, uuid in (("Firmware", DIS_FW_REV_UUID), ("Hardware", DIS_HW_REV_UUID)):
                try:
                    val = await client.read_gatt_char(uuid)
                    print(f"  {label:<10}: {val.decode('utf-8', errors='replace').strip()}")
                except Exception:
                    pass

        await client.start_notify(UART_NOTIFY_UUID, on_notify)
        try:
            cmd = build_16b_cmd(CMD_BATTERY)
            print(f"Sending Read Battery (0x03): {cmd.hex(' ')}")
            await client.write_gatt_char(UART_WRITE_UUID, cmd, response=True)
            level, charging = await asyncio.wait_for(result_future, timeout=response_timeout)
        finally:
            await client.stop_notify(UART_NOTIFY_UUID)

    return level, charging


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

    level, charging = await query_battery(target, args.response_timeout, args.info)
    status = "Charging" if charging else "Not charging"
    print(f"\nBattery Level : {level}%")
    print(f"Charging State: {status}")
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Connect to HK13_XXXX over BLE and query battery level (cmd 0x03)."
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
    parser.add_argument(
        "--response-timeout",
        type=float,
        default=5.0,
        help="BLE reply timeout in seconds (default: 5)",
    )
    parser.add_argument(
        "--info", action="store_true", help="Also read Firmware/Hardware revision (DIS 0x180A)"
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

#!/usr/bin/env python3
"""Bluetooth LE prototype CLI for investigating the Renpho R-Y002 Smart Tape Measure.

Provides BLE discovery (including MAC extraction from 0x1A10 manufacturer data),
full GATT service/characteristic inspection, live notification decoding (0x14 live
frames, 0x17 offline status, 0x96 offline records, 0x9A part sync, 0x10 part switch),
and safe control commands (unit, mode, init, offline sync).

Usage examples:
    uv run python scripts/renpho_tape_proto.py scan --timeout 10
    uv run python scripts/renpho_tape_proto.py inspect --name R-Y002 --read-all
    uv run python scripts/renpho_tape_proto.py listen --name R-Y002
    uv run python scripts/renpho_tape_proto.py listen --address <UUID_OR_MAC> --verbose
    uv run python scripts/renpho_tape_proto.py cmd --name R-Y002 --unit cm
    uv run python scripts/renpho_tape_proto.py cmd --name R-Y002 --mode circ
    uv run python scripts/renpho_tape_proto.py cmd --name R-Y002 --offline-sync
"""

from __future__ import annotations

import argparse
import asyncio
import datetime
import os
import select
import sys
import termios
import threading
import tty
from dataclasses import dataclass
from typing import Any

from bleak import BleakClient, BleakScanner
from bleak.backends.characteristic import BleakGATTCharacteristic
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

RENPHO_TAPE_COMPANY_ID = 0x1A10
RENPHO_TAPE_NAME_HINTS = ("r-y002", "es-tape", "r-y001", "renpho")

SVC_TAPE_UUID = "00001a10-0000-1000-8000-00805f9b34fb"
CHR_TAPE_WRITE_UUID = "00001a11-0000-1000-8000-00805f9b34fb"
CHR_TAPE_NOTIFY_UUID = "00001a12-0000-1000-8000-00805f9b34fb"

KNOWN_UUIDS: dict[str, str] = {
    "00001a10-0000-1000-8000-00805f9b34fb": "Renpho Tape Service (0x1A10)",
    "00001a11-0000-1000-8000-00805f9b34fb": "Renpho Tape Write (0x1A11)",
    "00001a12-0000-1000-8000-00805f9b34fb": "Renpho Tape Notify (0x1A12)",
    "0000180a-0000-1000-8000-00805f9b34fb": "Device Information Service (0x180A)",
    "00002a23-0000-1000-8000-00805f9b34fb": "System ID (0x2A23)",
    "00002a24-0000-1000-8000-00805f9b34fb": "Model Number String (0x2A24)",
    "00002a25-0000-1000-8000-00805f9b34fb": "Serial Number String (0x2A25)",
    "00002a26-0000-1000-8000-00805f9b34fb": "Firmware Revision String (0x2A26)",
    "00002a27-0000-1000-8000-00805f9b34fb": "Hardware Revision String (0x2A27)",
    "00002a28-0000-1000-8000-00805f9b34fb": "Software Revision String (0x2A28)",
    "00002a29-0000-1000-8000-00805f9b34fb": "Manufacturer Name String (0x2A29)",
    "00002a2a-0000-1000-8000-00805f9b34fb": "IEEE 11073-20601 Regulatory (0x2A2A)",
    "00002a50-0000-1000-8000-00805f9b34fb": "PnP ID (0x2A50)",
    "00001530-1212-efde-1523-785feabcd123": "Nordic DFU Service (0x1530)",
    "00001531-1212-efde-1523-785feabcd123": "DFU Control Point (0x1531)",
    "00001532-1212-efde-1523-785feabcd123": "DFU Packet (0x1532)",
    "00001534-1212-efde-1523-785feabcd123": "DFU Version (0x1534)",
}

# Hardware measurePart codes from Renpho BodyParts enum (f34687c)
BODY_PART_MAP: dict[int, str] = {
    0: "none/whr",
    1: "neck",
    2: "shoulder",
    3: "right_arm",
    4: "left_arm",
    5: "chest",
    6: "waist",
    7: "abdomen",
    8: "hip",
    9: "right_thigh",
    10: "left_thigh",
    11: "right_calf",
    12: "left_calf",
    13: "custom_1",
    14: "custom_2",
    15: "custom_3",
    16: "custom_4",
    17: "custom_5",
    18: "custom_6",
}


def build_frame(cmd: int, payload: bytes = b"") -> bytes:
    """Build a 55 AA framed command with trailing 8-bit sum checksum."""
    length = len(payload)
    body = bytes([0x55, 0xAA, cmd & 0xFF, (length >> 8) & 0xFF, length & 0xFF]) + payload
    checksum = sum(body) & 0xFF
    return body + bytes([checksum])


def verify_frame(data: bytes) -> tuple[bool, int, bytes]:
    """Validate 55 AA header, length, and 8-bit sum checksum.

    Returns (checksum_ok, cmd, payload).
    """
    if len(data) < 6 or data[0] != 0x55 or data[1] != 0xAA:
        return False, -1, b""
    cmd = data[2]
    declared_len = (data[3] << 8) | data[4]
    payload = data[5:-1]
    expected_sum = sum(data[:-1]) & 0xFF
    actual_sum = data[-1]
    ok = (expected_sum == actual_sum) and (len(payload) == declared_len)
    return ok, cmd, payload


def parse_mfg_mac(mfg_data: dict[int, bytes]) -> str | None:
    """Extract 6-byte MAC from 0x1A10 manufacturer data if present."""
    raw = mfg_data.get(RENPHO_TAPE_COMPANY_ID)
    if raw and len(raw) >= 10:
        mac_bytes = raw[4:10]
        return ":".join(f"{b:02X}" for b in mac_bytes)
    return None


@dataclass
class ScanHit:
    device: BLEDevice
    adv: AdvertisementData
    is_renpho_tape: bool
    mfg_mac: str | None


async def scan_devices(timeout: float, show_all: bool) -> list[ScanHit]:
    """Scan nearby BLE devices and highlight Renpho tape candidates."""
    discovered = await BleakScanner.discover(timeout=timeout, return_adv=True)
    hits: list[ScanHit] = []
    for dev, adv in discovered.values():
        name = (dev.name or adv.local_name or "").lower()
        uuids = [u.lower() for u in adv.service_uuids]
        mfg_mac = parse_mfg_mac(adv.manufacturer_data)
        is_tape = (
            RENPHO_TAPE_COMPANY_ID in adv.manufacturer_data
            or SVC_TAPE_UUID in uuids
            or any(hint in name for hint in RENPHO_TAPE_NAME_HINTS)
        )
        if show_all or is_tape:
            hits.append(ScanHit(device=dev, adv=adv, is_renpho_tape=is_tape, mfg_mac=mfg_mac))
    hits.sort(key=lambda h: (not h.is_renpho_tape, -(h.adv.rssi or -999)))
    return hits


async def resolve_target(address: str | None, name: str | None, timeout: float) -> BLEDevice:
    """Find a matching BLEDevice by address/UUID, MAC in 0x1A10 mfg data, or name."""
    target_addr = (address or os.environ.get("RENPHO_TAPE_ADDRESS") or "").strip().lower()
    target_name = (name or "R-Y002").strip().lower()

    discovered = await BleakScanner.discover(timeout=timeout, return_adv=True)
    for dev, adv in discovered.values():
        if target_addr:
            mfg_mac = (parse_mfg_mac(adv.manufacturer_data) or "").lower()
            if dev.address.lower() == target_addr or mfg_mac == target_addr:
                return dev
        else:
            dev_name = (dev.name or adv.local_name or "").lower()
            if target_name in dev_name:
                return dev

    if target_addr:
        raise RuntimeError(f"Device with address/MAC {target_addr!r} not found within {timeout}s.")
    raise RuntimeError(f"Device with name containing {target_name!r} not found within {timeout}s.")


def decode_notification(data: bytes) -> str:
    """Decode a 55 AA notification frame from R-Y002 into a human-readable string."""
    ok, cmd, payload = verify_frame(data)
    if cmd == -1:
        return f"RAW(non-55AA) hex={data.hex()}"

    status = "OK" if ok else "BAD_CSUM"

    if cmd == 0x14 and len(payload) == 12:
        raw_val = (payload[0] << 8) | payload[1]
        val_scaled = raw_val / 100.0
        byte2 = payload[2]
        part_code = payload[3]
        action = payload[4]
        unit = payload[5]
        mode = payload[6]
        collect_bits = int.from_bytes(payload[7:10], "big")
        battery = payload[10]
        switch = payload[11]
        part_name = BODY_PART_MAP.get(part_code, f"unknown({part_code})")
        return (
            f"LIVE[0x14 {status}] val={val_scaled:.2f} (raw={raw_val}) "
            f"b2=0x{byte2:02x} part={part_code}({part_name}) action={action} "
            f"unit={unit} mode={mode} bat={battery}(0x{battery:02x}) "
            f"sw={switch} bits=0x{collect_bits:06x} | hex={data.hex()}"
        )

    if cmd == 0x17 and len(payload) == 2:
        offline_status = payload[0]
        offline_count = payload[1]
        return (
            f"OFFLINE_STATUS[0x17 {status}] status={offline_status} "
            f"count={offline_count} | hex={data.hex()}"
        )

    if cmd == 0x10 and len(payload) >= 1:
        part_code = payload[0]
        part_name = BODY_PART_MAP.get(part_code, f"unknown({part_code})")
        return f"SWITCH_PART[0x10 {status}] part={part_code}({part_name}) | hex={data.hex()}"

    if cmd == 0x96 and len(payload) >= 2:
        page = payload[0]
        rec_idx = payload[1]
        if page == 3 and len(payload) == 14:
            elapsed_s = int.from_bytes(payload[2:6], "big")
            parts = {
                "neck": ((payload[6] << 8) | payload[7]) / 100.0,
                "shoulder": ((payload[8] << 8) | payload[9]) / 100.0,
                "right_arm": ((payload[10] << 8) | payload[11]) / 100.0,
                "left_arm": ((payload[12] << 8) | payload[13]) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=3 rec={rec_idx} "
                f"elapsed_s={elapsed_s} parts={parts} | hex={data.hex()}"
            )
        if page == 2 and len(payload) == 14:
            parts = {
                "chest": ((payload[2] << 8) | payload[3]) / 100.0,
                "waist": ((payload[4] << 8) | payload[5]) / 100.0,
                "abdomen": ((payload[6] << 8) | payload[7]) / 100.0,
                "hip": ((payload[8] << 8) | payload[9]) / 100.0,
                "right_thigh": ((payload[10] << 8) | payload[11]) / 100.0,
                "left_thigh": ((payload[12] << 8) | payload[13]) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=2 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        if page == 1 and len(payload) == 14:
            parts = {
                "right_calf": ((payload[2] << 8) | payload[3]) / 100.0,
                "left_calf": ((payload[4] << 8) | payload[5]) / 100.0,
                "custom_1": ((payload[6] << 8) | payload[7]) / 100.0,
                "custom_2": ((payload[8] << 8) | payload[9]) / 100.0,
                "custom_3": ((payload[10] << 8) | payload[11]) / 100.0,
                "custom_4": ((payload[12] << 8) | payload[13]) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=1 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        if page == 0 and len(payload) == 6:
            parts = {
                "custom_5": ((payload[2] << 8) | payload[3]) / 100.0,
                "custom_6": ((payload[4] << 8) | payload[5]) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=0 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        vals = [((payload[i] << 8) | payload[i + 1]) / 100.0 for i in range(2, len(payload) - 1, 2)]
        return (
            f"OFFLINE_DATA[0x96 {status}] page={page} rec={rec_idx} "
            f"vals={vals} | hex={data.hex()}"
        )

    if cmd == 0x9A and len(payload) == 14:
        page = payload[0]
        data_status = payload[1]
        vals = [((payload[i] << 8) | payload[i + 1]) / 100.0 for i in range(2, 14, 2)]
        return (
            f"ONLINE_SYNC[0x9A {status}] page={page} status={data_status} "
            f"vals={vals} | hex={data.hex()}"
        )

    return (
        f"CMD[0x{cmd:02x} {status}] len={len(payload)} "
        f"payload={payload.hex()} | hex={data.hex()}"
    )


async def cmd_scan(args: argparse.Namespace) -> int:
    print(f"Scanning BLE for {args.timeout:.1f}s...")
    hits = await scan_devices(args.timeout, args.all)
    if not hits:
        print("No matching devices found.")
        return 1
    for h in hits:
        tag = "[RENPHO-TAPE]" if h.is_renpho_tape else "[OTHER]"
        name = h.device.name or h.adv.local_name or "<unnamed>"
        mfg = {hex(k): v.hex() for k, v in h.adv.manufacturer_data.items()}
        mac_str = f" mac={h.mfg_mac}" if h.mfg_mac else ""
        print(
            f"{tag} {h.device.address} | name={name!r} | rssi={h.adv.rssi}{mac_str} "
            f"| uuids={h.adv.service_uuids} | mfg={mfg}"
        )
    return 0


async def cmd_inspect(args: argparse.Namespace) -> int:
    dev = await resolve_target(args.address, args.name, args.scan_timeout)
    print(f"Connecting to {dev.address} ({dev.name})...")
    async with BleakClient(dev, timeout=15.0) as client:
        print(f"Connected: {client.is_connected}")
        for svc in client.services:
            svc_label = KNOWN_UUIDS.get(svc.uuid.lower(), svc.description or "Unknown")
            print(f"\nService: {svc.uuid} ({svc_label})")
            for ch in svc.characteristics:
                ch_label = KNOWN_UUIDS.get(ch.uuid.lower(), ch.description or "Unknown")
                props = ",".join(ch.properties)
                print(f"  Char: {ch.uuid} ({ch_label}) | props=[{props}]")
                if args.read_all and "read" in ch.properties:
                    try:
                        val = await client.read_gatt_char(ch.uuid)
                        ascii_preview = val.decode("utf-8", errors="replace")
                        print(f"    Value: hex={val.hex()} | text={ascii_preview!r}")
                    except Exception as exc:
                        print(f"    Read error: {exc}")
    return 0


def _wait_for_q_key(stop_flag: threading.Event) -> None:
    """Block in a worker thread until 'q'/'Q' is pressed on a TTY or stop_flag is set."""
    fd = sys.stdin.fileno()
    old_attrs = termios.tcgetattr(fd)
    try:
        tty.setcbreak(fd)
        while not stop_flag.is_set():
            ready, _, _ = select.select([sys.stdin], [], [], 0.2)
            if ready:
                ch = sys.stdin.read(1)
                if ch.lower() == "q":
                    return
    finally:
        termios.tcsetattr(fd, termios.TCSADRAIN, old_attrs)


async def cmd_listen(args: argparse.Namespace) -> int:
    dev = await resolve_target(args.address, args.name, args.scan_timeout)
    print(f"Connecting to {dev.address} ({dev.name})...")
    last_line: str | None = None
    suppressed = 0
    disconnected_event = asyncio.Event()

    async with BleakClient(
        dev,
        timeout=15.0,
        disconnected_callback=lambda _c: disconnected_event.set(),
    ) as client:
        print(f"Connected: {client.is_connected}. Subscribing to {CHR_TAPE_NOTIFY_UUID}...")

        def on_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            nonlocal last_line, suppressed
            raw = bytes(data)
            decoded = decode_notification(raw)
            if not args.verbose and decoded == last_line:
                suppressed += 1
                return
            if suppressed > 0:
                print(f"  (... repeated {suppressed}x)")
                suppressed = 0
            ts = datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3]
            print(f"[{ts}] {decoded}")
            last_line = decoded

        await client.start_notify(CHR_TAPE_NOTIFY_UUID, on_notify)

        if args.init:
            pkt = build_frame(0x9A, b"\x01")
            print(f"Sending init command 0x9A: {pkt.hex()}")
            await client.write_gatt_char(CHR_TAPE_WRITE_UUID, pkt, response=True)

        print(
            "Listening... (Pull tape or press buttons to observe changes; "
            "press Q or Ctrl+C to exit)"
        )

        stop_flag = threading.Event()
        wait_tasks: list[asyncio.Task[Any]] = [
            asyncio.create_task(disconnected_event.wait()),
        ]
        if sys.stdin.isatty():
            wait_tasks.append(asyncio.create_task(asyncio.to_thread(_wait_for_q_key, stop_flag)))

        try:
            done, pending = await asyncio.wait(wait_tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in pending:
                task.cancel()
            if disconnected_event.is_set():
                print("\nDevice disconnected.")
            elif done:
                print("\nExiting (Q pressed).")
        except asyncio.CancelledError:
            pass
        finally:
            stop_flag.set()

        if suppressed > 0:
            print(f"  (... repeated {suppressed}x)")
        if client.is_connected:
            await client.stop_notify(CHR_TAPE_NOTIFY_UUID)
    return 0


async def cmd_send(args: argparse.Namespace) -> int:
    packets: list[tuple[str, bytes]] = []
    if args.unit:
        val = 1 if args.unit == "cm" else 2
        packets.append((f"set_unit({args.unit})", build_frame(0x91, bytes([val]))))
    if args.mode:
        val = 0 if args.mode == "linear" else 1
        packets.append((f"set_mode({args.mode})", build_frame(0x92, bytes([val]))))
    if args.init:
        packets.append(("init(0x9A)", build_frame(0x9A, b"\x01")))
    if args.offline_sync:
        packets.append(("offline_sync(0x95)", build_frame(0x95, b"\x00")))
    if args.parts:
        part_name_to_code = {name: code for code, name in BODY_PART_MAP.items() if code >= 1}
        mask = 0
        raw_tokens = [tok.strip().lower() for tok in args.parts.split(",") if tok.strip()]
        if raw_tokens == ["all"]:
            mask = 0x000FFF
        else:
            for tok in raw_tokens:
                if tok not in part_name_to_code:
                    valid = ", ".join(sorted(part_name_to_code))
                    raise ValueError(f"Unknown body part {tok!r}. Valid: all, {valid}")
                mask |= 1 << (part_name_to_code[tok] - 1)
        payload = bytes([args.collect_mode]) + mask.to_bytes(3, "big")
        packets.append(
            (f"set_parts(mode={args.collect_mode}, mask=0x{mask:06x})", build_frame(0x93, payload))
        )
    if args.raw:
        raw_bytes = bytes.fromhex(args.raw.replace(" ", ""))
        packets.append(("raw", raw_bytes))

    if not packets:
        print(
            "No command specified. Use --unit, --mode, --parts, --init, --offline-sync, or --raw."
        )
        return 2

    dev = await resolve_target(args.address, args.name, args.scan_timeout)
    print(f"Connecting to {dev.address} ({dev.name})...")
    async with BleakClient(dev, timeout=15.0) as client:

        def on_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            ts = datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3]
            print(f"[{ts}] NOTIFY: {decode_notification(bytes(data))}")

        await client.start_notify(CHR_TAPE_NOTIFY_UUID, on_notify)
        for label, pkt in packets:
            print(f"Writing {label}: {pkt.hex()}")
            await client.write_gatt_char(CHR_TAPE_WRITE_UUID, pkt, response=True)
            await asyncio.sleep(0.3)

        print(f"Waiting {args.wait:.1f}s for responses...")
        await asyncio.sleep(args.wait)
        await client.stop_notify(CHR_TAPE_NOTIFY_UUID)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Renpho R-Y002 Smart Tape Measure BLE Prototype CLI"
    )
    sub = parser.add_subparsers(dest="subcommand", required=True)

    p_scan = sub.add_parser("scan", help="Scan for nearby Renpho tape devices")
    p_scan.add_argument("--timeout", type=float, default=8.0, help="Scan duration in seconds")
    p_scan.add_argument("--all", action="store_true", help="Include non-Renpho BLE devices")

    p_insp = sub.add_parser("inspect", help="Inspect GATT services & characteristics")
    p_insp.add_argument("--address", help="BLE MAC or CoreBluetooth UUID (or RENPHO_TAPE_ADDRESS)")
    p_insp.add_argument("--name", default="R-Y002", help="Advertised name substring")
    p_insp.add_argument("--scan-timeout", type=float, default=8.0)
    p_insp.add_argument("--read-all", action="store_true", help="Read all readable characteristics")

    p_list = sub.add_parser("listen", help="Listen & decode live 0x1A12 notifications")
    p_list.add_argument("--address", help="BLE MAC or CoreBluetooth UUID (or RENPHO_TAPE_ADDRESS)")
    p_list.add_argument("--name", default="R-Y002", help="Advertised name substring")
    p_list.add_argument("--scan-timeout", type=float, default=8.0)
    p_list.add_argument("--init", action="store_true", help="Send 0x9A init after subscribing")
    p_list.add_argument("--verbose", action="store_true", help="Print repeated identical frames")

    p_cmd = sub.add_parser("cmd", help="Send control commands to the tape measure")
    p_cmd.add_argument("--address", help="BLE MAC or CoreBluetooth UUID (or RENPHO_TAPE_ADDRESS)")
    p_cmd.add_argument("--name", default="R-Y002", help="Advertised name substring")
    p_cmd.add_argument("--scan-timeout", type=float, default=8.0)
    p_cmd.add_argument("--unit", choices=["cm", "in"], help="Switch tape display unit")
    p_cmd.add_argument("--mode", choices=["linear", "circ"], help="Switch linear vs circ mode")
    p_cmd.add_argument("--init", action="store_true", help="Send 0x9A init packet")
    p_cmd.add_argument(
        "--parts",
        help="Comma-separated body parts to enable via 0x93 (e.g. chest,waist,hip or all)",
    )
    p_cmd.add_argument(
        "--collect-mode",
        type=int,
        choices=[0, 1, 2],
        default=1,
        help="Mode byte for 0x93 --parts (0=all, 1=favorites/custom, 2=free; default: 1)",
    )
    p_cmd.add_argument("--offline-sync", action="store_true", help="Request offline data (0x95)")
    p_cmd.add_argument("--raw", help="Send raw hex bytes (e.g. '55aa9100010192')")
    p_cmd.add_argument("--wait", type=float, default=3.0, help="Wait seconds for notifications")

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    handlers: dict[str, Any] = {
        "scan": cmd_scan,
        "inspect": cmd_inspect,
        "listen": cmd_listen,
        "cmd": cmd_send,
    }
    try:
        return asyncio.run(handlers[args.subcommand](args))
    except KeyboardInterrupt:
        print("\nInterrupted.")
        return 130
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

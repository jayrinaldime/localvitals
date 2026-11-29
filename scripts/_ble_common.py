#!/usr/bin/env python3
"""Thin CLI/BLE helper facade for standalone HK13_XXXX diagnostic scripts.

Delegates all GATT UUIDs, BCD conversion, 16-byte & BigData framing, CRC-16,
and BLE discovery directly to the shared `core` library (zero duplicated logic).
"""

from __future__ import annotations

import argparse
import asyncio
import sys
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager

from bleak import BleakClient
from bleak.backends.device import BLEDevice

from core.ble.discovery import discover_watch as find_watch
from core.ble.framer import (
    BigDataReassembler,
    build_16b_cmd,
    build_bigdata_cmd,
    crc16_modbus,
    verify_16b_packet,
)
from core.config import DEFAULT_DEVICE_MAC as DEFAULT_MAC
from core.config import DEFAULT_DEVICE_NAME as DEFAULT_NAME
from core.protocol.bcd import from_bcd, to_bcd
from core.protocol.constants import (
    BIGDATA_NOTIFY_UUID,
    BIGDATA_SERVICE_UUID,
    BIGDATA_WRITE_UUID,
    DIS_FW_REV_UUID,
    DIS_HW_REV_UUID,
    UART_NOTIFY_UUID,
    UART_SERVICE_UUID,
    UART_WRITE_UUID,
)

__all__ = [
    "BIGDATA_NOTIFY_UUID",
    "BIGDATA_SERVICE_UUID",
    "BIGDATA_WRITE_UUID",
    "DEFAULT_MAC",
    "DEFAULT_NAME",
    "DIS_FW_REV_UUID",
    "DIS_HW_REV_UUID",
    "UART_NOTIFY_UUID",
    "UART_SERVICE_UUID",
    "UART_WRITE_UUID",
    "add_ble_args",
    "build_16b_cmd",
    "build_bigdata_cmd",
    "connect_watch",
    "crc16_modbus",
    "find_watch",
    "from_bcd",
    "resolve_target",
    "run_main",
    "send_16b_multi",
    "send_16b_single",
    "send_bigdata",
    "to_bcd",
    "verify_16b_packet",
]


def add_ble_args(parser: argparse.ArgumentParser) -> None:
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
        "--timeout", type=float, default=10.0, help="BLE response timeout in seconds (default: 10)"
    )
    parser.add_argument("--raw", action="store_true", help="Print raw hex packets")


async def resolve_target(args: argparse.Namespace) -> BLEDevice | str:
    if args.address:
        print(f"Connecting directly to {args.address}...")
        return args.address
    print(
        f"Scanning for '{args.name}' / {args.mac} (up to {args.scan_timeout:.0f}s)...\n"
        f"  (Tip: make sure the watch is disconnected from your phone so it advertises.)"
    )
    device = await find_watch(args.name, args.mac, args.scan_timeout)
    if device is None:
        raise RuntimeError(
            f"Watch '{args.name}' ({args.mac}) not found within {args.scan_timeout:.0f}s."
        )
    print(f"Found watch: name={device.name!r}, address={device.address}")
    return device


@asynccontextmanager
async def connect_watch(args: argparse.Namespace) -> AsyncIterator[BleakClient]:
    target = await resolve_target(args)
    async with BleakClient(target) as client:
        print(f"Connected to {client.address}")
        await asyncio.sleep(0.5)
        yield client


async def send_16b_single(
    client: BleakClient,
    cmd_id: int,
    payload: bytes = b"",
    timeout: float = 10.0,
    raw: bool = False,
) -> bytes:
    """Send a 16-byte command and wait for a single 16-byte response for cmd_id."""
    fut: asyncio.Future[bytes] = asyncio.get_running_loop().create_future()

    def on_notify(_sender: object, data_ba: bytearray) -> None:
        data = bytes(data_ba)
        if raw:
            print(f"  [RX 16B] {data.hex(' ')}")
        if not verify_16b_packet(data):
            return
        if (data[0] & 0x7F) != (cmd_id & 0x7F):
            return
        if fut.done():
            return
        if data[0] & 0x80:
            fut.set_exception(
                RuntimeError(f"Watch returned error for 0x{cmd_id:02X}: {data.hex(' ')}")
            )
            return
        fut.set_result(data)

    pkt = build_16b_cmd(cmd_id, payload)
    if raw:
        print(f"  [TX 16B] {pkt.hex(' ')}")

    await client.start_notify(UART_NOTIFY_UUID, on_notify)
    try:
        await client.write_gatt_char(UART_WRITE_UUID, pkt, response=True)
        return await asyncio.wait_for(fut, timeout=timeout)
    finally:
        await client.stop_notify(UART_NOTIFY_UUID)


async def send_16b_multi(
    client: BleakClient,
    cmd_id: int,
    payload: bytes,
    on_packet: Callable[[bytes], bool],
    timeout: float = 10.0,
    raw: bool = False,
) -> None:
    """Send a 16-byte command and collect packets until on_packet(payload_14b) returns False."""
    done_event = asyncio.Event()
    error_holder: list[Exception] = []

    def on_notify(_sender: object, data_ba: bytearray) -> None:
        data = bytes(data_ba)
        if raw:
            print(f"  [RX 16B] {data.hex(' ')}")
        if not verify_16b_packet(data):
            return
        if (data[0] & 0x7F) != (cmd_id & 0x7F):
            return
        if done_event.is_set():
            return
        if data[0] & 0x80:
            error_holder.append(
                RuntimeError(f"Watch returned error for 0x{cmd_id:02X}: {data.hex(' ')}")
            )
            done_event.set()
            return
        try:
            keep_going = on_packet(data[1:15])
            if not keep_going:
                done_event.set()
        except Exception as exc:
            error_holder.append(exc)
            done_event.set()

    pkt = build_16b_cmd(cmd_id, payload)
    if raw:
        print(f"  [TX 16B] {pkt.hex(' ')}")

    await client.start_notify(UART_NOTIFY_UUID, on_notify)
    try:
        await client.write_gatt_char(UART_WRITE_UUID, pkt, response=True)
        await asyncio.wait_for(done_event.wait(), timeout=timeout)
    finally:
        await client.stop_notify(UART_NOTIFY_UUID)

    if error_holder:
        raise error_holder[0]


async def send_bigdata(
    client: BleakClient,
    cmd_id: int,
    payload: bytes = b"",
    timeout: float = 15.0,
    raw: bool = False,
) -> bytes:
    """Send a 0xBC BigData command and return the reassembled, CRC-verified payload bytes."""
    fut: asyncio.Future[bytes] = asyncio.get_running_loop().create_future()
    reassembler = BigDataReassembler(cmd_id)

    def on_notify(_sender: object, chunk_ba: bytearray) -> None:
        chunk = bytes(chunk_ba)
        if raw:
            print(f"  [RX BD ] {chunk.hex(' ')}")
        if fut.done():
            return
        try:
            done_payload = reassembler.feed(chunk)
        except Exception as exc:
            fut.set_exception(exc)
            return
        if done_payload is not None:
            fut.set_result(done_payload)

    frame = build_bigdata_cmd(cmd_id, payload)
    if raw:
        print(f"  [TX BD ] {frame.hex(' ')}")

    chunk_size = max(20, (client.mtu_size or 23) - 3)
    await client.start_notify(BIGDATA_NOTIFY_UUID, on_notify)
    try:
        for i in range(0, len(frame), chunk_size):
            await client.write_gatt_char(
                BIGDATA_WRITE_UUID, frame[i : i + chunk_size], response=True
            )
        return await asyncio.wait_for(fut, timeout=timeout)
    finally:
        await client.stop_notify(BIGDATA_NOTIFY_UUID)


def run_main(
    coro_fn: Callable[[argparse.Namespace], object], parser: argparse.ArgumentParser
) -> None:
    args = parser.parse_args()
    try:
        rc = asyncio.run(coro_fn(args))
        sys.exit(int(rc) if isinstance(rc, int) else 0)
    except KeyboardInterrupt:
        print("\nCancelled.")
        sys.exit(130)
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        sys.exit(2)

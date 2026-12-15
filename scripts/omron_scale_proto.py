#!/usr/bin/env python3
"""Bluetooth LE prototype CLI for investigating the Omron 703T (HBF-703T / KRD-703T) scale.

Provides safe discovery, full GATT service/characteristic inspection, OS pairing checks,
live notification/indication listening, and optional Omron unlock/pairing probes.

Usage examples:
    uv run python scripts/omron_scale_proto.py scan --timeout 15
    uv run python scripts/omron_scale_proto.py inspect --name BLESmart --read-all
    uv run python scripts/omron_scale_proto.py listen --address <UUID_OR_MAC> --duration 30
    uv run python scripts/omron_scale_proto.py pair-probe --address <UUID_OR_MAC>
"""

from __future__ import annotations

import argparse
import asyncio
import contextlib
import datetime
import os
import sys
import time
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass
from pathlib import Path

from bleak import BleakClient, BleakScanner
from bleak.backends.characteristic import BleakGATTCharacteristic
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

# Omron Healthcare Bluetooth SIG Company ID
OMRON_COMPANY_ID = 0x020E

# Common Omron advertised name substrings
OMRON_NAME_HINTS = ("blesmart", "omron", "hbf", "krd", "703t", "bcm")

# Known Standard SIG & Omron Proprietary UUIDs (lowercase for comparison)
KNOWN_UUIDS: dict[str, str] = {
    # Standard SIG Services
    "00001800-0000-1000-8000-00805f9b34fb": "Generic Access (0x1800)",
    "00001801-0000-1000-8000-00805f9b34fb": "Generic Attribute (0x1801)",
    "00001805-0000-1000-8000-00805f9b34fb": "Current Time Service (0x1805)",
    "0000180a-0000-1000-8000-00805f9b34fb": "Device Information Service (0x180A)",
    "0000180f-0000-1000-8000-00805f9b34fb": "Battery Service (0x180F)",
    "0000181b-0000-1000-8000-00805f9b34fb": "Body Composition Service (0x181B)",
    "0000181c-0000-1000-8000-00805f9b34fb": "User Data Service (0x181C)",
    "0000181d-0000-1000-8000-00805f9b34fb": "Weight Scale Service (0x181D)",
    "0000fe4a-0000-1000-8000-00805f9b34fb": "OMRON HEALTHCARE Vendor Service (0xFE4A)",
    # Standard SIG Characteristics
    "00002a19-0000-1000-8000-00805f9b34fb": "Battery Level (0x2A19)",
    "00002a23-0000-1000-8000-00805f9b34fb": "System ID (0x2A23)",
    "00002a24-0000-1000-8000-00805f9b34fb": "Model Number String (0x2A24)",
    "00002a25-0000-1000-8000-00805f9b34fb": "Serial Number String (0x2A25)",
    "00002a26-0000-1000-8000-00805f9b34fb": "Firmware Revision String (0x2A26)",
    "00002a27-0000-1000-8000-00805f9b34fb": "Hardware Revision String (0x2A27)",
    "00002a28-0000-1000-8000-00805f9b34fb": "Software Revision String (0x2A28)",
    "00002a29-0000-1000-8000-00805f9b34fb": "Manufacturer Name String (0x2A29)",
    "00002a2a-0000-1000-8000-00805f9b34fb": "IEEE 11073-20601 Regulatory (0x2A2A)",
    "00002a2b-0000-1000-8000-00805f9b34fb": "Current Time (0x2A2B)",
    "00002a52-0000-1000-8000-00805f9b34fb": "Record Access Control Point (0x2A52)",
    "00002a85-0000-1000-8000-00805f9b34fb": "Date of Birth (0x2A85)",
    "00002a8c-0000-1000-8000-00805f9b34fb": "Gender (0x2A8C)",
    "00002a8e-0000-1000-8000-00805f9b34fb": "Height (0x2A8E)",
    "00002a99-0000-1000-8000-00805f9b34fb": "Database Change Increment (0x2A99)",
    "00002a9a-0000-1000-8000-00805f9b34fb": "User Index (0x2A9A)",
    "00002a9b-0000-1000-8000-00805f9b34fb": "Body Composition Feature (0x2A9B)",
    "00002a9c-0000-1000-8000-00805f9b34fb": "Body Composition Measurement (0x2A9C)",
    "00002a9d-0000-1000-8000-00805f9b34fb": "Weight Measurement (0x2A9D)",
    "00002a9e-0000-1000-8000-00805f9b34fb": "Weight Scale Feature (0x2A9E)",
    "00002a9f-0000-1000-8000-00805f9b34fb": "User Control Point (0x2A9F)",
    # Omron Proprietary Custom Service & Characteristics (omblepy / openScale family)
    "ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b": "Omron Custom Service",
    "b305b680-aee7-11e1-a730-0002a5d5c51b": "Omron Pairing / Unlock",
    "db5b55e0-aee7-11e1-965e-0002a5d5c51b": "Omron TX Channel 0",
    "e0b8a060-aee7-11e1-92f4-0002a5d5c51b": "Omron TX Channel 1",
    "0ae12b00-aee8-11e1-a192-0002a5d5c51b": "Omron TX Channel 2",
    "10e1ba60-aee8-11e1-89e5-0002a5d5c51b": "Omron TX Channel 3",
    "49123040-aee8-11e1-a74d-0002a5d5c51b": "Omron RX Channel 0",
    "4d0bf320-aee8-11e1-a0d9-0002a5d5c51b": "Omron RX Channel 1",
    "5128ce60-aee8-11e1-b84b-0002a5d5c51b": "Omron RX Channel 2",
    "560f1420-aee8-11e1-8184-0002a5d5c51b": "Omron RX Channel 3",
    "5df5e817-a945-4f81-89c0-3d4e9759c07c": "Omron Alt Custom Service",
    "8ff2ddfb-4a52-4ce5-85a4-d2f97917792a": "Omron Body Composition Measurement",
    "547df234-6043-43d6-81a3-1dc46fa5245e": "Omron Alt Control / Status",
}

OMRON_UNLOCK_CHAR_UUID = "b305b680-aee7-11e1-a730-0002a5d5c51b"
CURRENT_TIME_CHAR_UUID = "00002a2b-0000-1000-8000-00805f9b34fb"
WEIGHT_MEASUREMENT_UUID = "00002a9d-0000-1000-8000-00805f9b34fb"
BODY_COMP_MEASUREMENT_UUID = "00002a9c-0000-1000-8000-00805f9b34fb"
UCP_CHAR_UUID = "00002a9f-0000-1000-8000-00805f9b34fb"
RACP_CHAR_UUID = "00002a52-0000-1000-8000-00805f9b34fb"
USER_INDEX_CHAR_UUID = "00002a9a-0000-1000-8000-00805f9b34fb"
DOB_CHAR_UUID = "00002a85-0000-1000-8000-00805f9b34fb"
GENDER_CHAR_UUID = "00002a8c-0000-1000-8000-00805f9b34fb"
HEIGHT_CHAR_UUID = "00002a8e-0000-1000-8000-00805f9b34fb"
OMRON_BODY_COMP_UUID = "8ff2ddfb-4a52-4ce5-85a4-d2f97917792a"
OMRON_ALT_CTRL_UUID = "547df234-6043-43d6-81a3-1dc46fa5245e"

WLP_TX_CHARS = (
    "db5b55e0-aee7-11e1-965e-0002a5d5c51b",
    "e0b8a060-aee7-11e1-92f4-0002a5d5c51b",
    "0ae12b00-aee8-11e1-a192-0002a5d5c51b",
    "10e1ba60-aee8-11e1-89e5-0002a5d5c51b",
)
WLP_RX_CHARS = (
    "49123040-aee8-11e1-a74d-0002a5d5c51b",
    "4d0bf320-aee8-11e1-a0d9-0002a5d5c51b",
    "5128ce60-aee8-11e1-b84b-0002a5d5c51b",
    "560f1420-aee8-11e1-8184-0002a5d5c51b",
)
WLP_SLOT_BASES_703T = (0x02C0, 0x0890, 0x0E60, 0x1430)
WLP_RECORD_SIZE_703T = 48
WLP_RECORDS_PER_SLOT = 30
WLP_MAX_READ_BLOCK = 0x20


@dataclass
class ScanCandidate:
    device: BLEDevice
    adv: AdvertisementData
    is_omron_match: bool
    match_reasons: list[str]


def label_uuid(uuid: str) -> str:
    """Return a human-readable label for a known UUID, or empty string."""
    return KNOWN_UUIDS.get(uuid.lower(), "")


def format_mfg(mfg: dict[int, bytes]) -> str:
    if not mfg:
        return "-"
    return ", ".join(f"0x{cid:04X}:{data.hex()}" for cid, data in mfg.items())


def format_value(raw: bytes) -> str:
    """Format raw bytes as hex plus printable ASCII/UTF-8 when applicable."""
    hex_str = raw.hex(" ")
    try:
        text = raw.decode("utf-8")
        if text and all(32 <= ord(c) < 127 for c in text):
            return f"{hex_str}  (str: {text!r})"
    except UnicodeDecodeError:
        pass
    return hex_str


def evaluate_candidate(device: BLEDevice, adv: AdvertisementData) -> ScanCandidate:
    reasons: list[str] = []
    name = (adv.local_name or device.name or "").lower()
    for hint in OMRON_NAME_HINTS:
        if hint in name:
            reasons.append(f"name:{hint}")
            break

    if OMRON_COMPANY_ID in adv.manufacturer_data:
        reasons.append("mfg:0x020E(Omron)")

    for suuid in adv.service_uuids:
        low = suuid.lower()
        if any(k in low for k in ("fe4a", "181d", "181b", "181c", "ecbe3980", "5df5e817")):
            reasons.append(f"svc:{label_uuid(low) or suuid}")

    return ScanCandidate(
        device=device,
        adv=adv,
        is_omron_match=bool(reasons),
        match_reasons=reasons,
    )


async def scan_devices(timeout: float, adapter: str | None = None) -> list[ScanCandidate]:
    seen: dict[str, tuple[BLEDevice, AdvertisementData]] = {}

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        seen[device.address] = (device, adv)

    scanner_kwargs: dict[str, object] = {"detection_callback": on_detect}
    if adapter:
        scanner_kwargs["adapter"] = adapter
    scanner = BleakScanner(**scanner_kwargs)
    await scanner.start()
    await asyncio.sleep(timeout)
    await scanner.stop()

    candidates = [evaluate_candidate(dev, adv) for dev, adv in seen.values()]
    candidates.sort(key=lambda c: (not c.is_omron_match, -c.adv.rssi))
    return candidates


async def resolve_target(
    address: str | None,
    name_filter: str | None,
    scan_timeout: float,
    adapter: str | None = None,
) -> BLEDevice | str:
    if address:
        print(f"Using explicit target address: {address}")
        return address

    print(
        f"Scanning for Omron scale (timeout={scan_timeout:.0f}s, "
        f"name_filter={name_filter or 'auto'}, adapter={adapter or 'default'})...\n"
        "  Tip: Press the Bluetooth button on the Omron 703T or step on it to wake BLE."
    )
    found_event = asyncio.Event()
    matched_device: list[BLEDevice] = []

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if found_event.is_set():
            return
        cand = evaluate_candidate(device, adv)
        dev_name = adv.local_name or device.name or ""
        if name_filter:
            if name_filter.lower() in dev_name.lower():
                print(f"Matched '{dev_name}' ({device.address}, RSSI={adv.rssi} dBm)")
                matched_device.append(device)
                found_event.set()
        elif cand.is_omron_match:
            print(
                f"Matched Omron candidate '{dev_name or '<unnamed>'}' "
                f"({device.address}, RSSI={adv.rssi} dBm, reasons={cand.match_reasons})"
            )
            matched_device.append(device)
            found_event.set()

    scanner_kwargs: dict[str, object] = {"detection_callback": on_detect}
    if adapter:
        scanner_kwargs["adapter"] = adapter
    scanner = BleakScanner(**scanner_kwargs)
    await scanner.start()
    try:
        await asyncio.wait_for(found_event.wait(), timeout=scan_timeout)
    except TimeoutError:
        pass
    finally:
        await scanner.stop()

    if matched_device:
        return matched_device[0]

    raise RuntimeError(
        "No matching Omron scale found during scan. "
        "Run `scan --all` to inspect nearby BLE advertisements."
    )


def client_kwargs(timeout: float, adapter: str | None) -> dict[str, object]:
    kw: dict[str, object] = {"timeout": timeout}
    if adapter:
        kw["adapter"] = adapter
    return kw


async def cmd_scan(args: argparse.Namespace) -> int:
    adapter_label = args.adapter or "default"
    print(f"Scanning BLE advertisements for {args.timeout:.0f}s (adapter={adapter_label})...")
    candidates = await scan_devices(args.timeout, adapter=args.adapter)
    shown = 0
    for cand in candidates:
        name = cand.adv.local_name or cand.device.name or "<unnamed>"
        if not args.all and not cand.is_omron_match and name == "<unnamed>":
            continue
        shown += 1
        tag = f"  <<< MATCH ({', '.join(cand.match_reasons)})" if cand.is_omron_match else ""
        svcs = ", ".join(label_uuid(u) or u for u in cand.adv.service_uuids) or "-"
        mfg = format_mfg(cand.adv.manufacturer_data)
        print(
            f"  {cand.adv.rssi:>4d} dBm | {cand.device.address:<36} | {name:<22} | "
            f"mfg={mfg} | svcs={svcs}{tag}"
        )
    print(f"\nDisplayed {shown} device(s) out of {len(candidates)} total discovered.")
    return 0


async def maybe_pair(client: BleakClient, do_pair: bool) -> None:
    if not do_pair:
        return
    print("Attempting OS-level BLE pairing (`client.pair()`)...")
    try:
        paired = await client.pair()
        print(f"  client.pair() -> {paired}")
    except NotImplementedError:
        print(
            "  Note: client.pair() is not implemented on this OS backend "
            "(macOS pairs on demand)."
        )
    except Exception as exc:
        print(f"  Warning: client.pair() raised {type(exc).__name__}: {exc}")


@asynccontextmanager
async def connect_client(
    target: BLEDevice | str,
    timeout: float,
    adapter: str | None,
) -> AsyncIterator[BleakClient]:
    """Connect with 1 automatic retry on transient BlueZ service-discovery disconnect."""
    client: BleakClient | None = None
    last_exc: Exception | None = None
    for attempt in range(2):
        candidate = BleakClient(target, **client_kwargs(timeout, adapter))
        try:
            await candidate.__aenter__()
            client = candidate
            break
        except Exception as exc:
            last_exc = exc
            if attempt == 0:
                print(f"Connect attempt 1 failed ({type(exc).__name__}: {exc}); retrying...")
                await asyncio.sleep(0.5)
    if client is None:
        assert last_exc is not None
        raise last_exc
    try:
        yield client
    finally:
        await client.__aexit__(None, None, None)


async def cmd_inspect(args: argparse.Namespace) -> int:
    target = await resolve_target(args.address, args.name, args.scan_timeout, adapter=args.adapter)
    async with connect_client(target, args.timeout, args.adapter) as client:
        print(f"Connected: {client.is_connected} (address={client.address})")
        await maybe_pair(client, args.pair)

        print("\n=== GATT Services & Characteristics ===")
        for service in client.services:
            svc_label = label_uuid(service.uuid)
            svc_tag = f" [{svc_label}]" if svc_label else ""
            print(f"\nService {service.uuid} (handle=0x{service.handle:04X}){svc_tag}")
            for char in service.characteristics:
                char_label = label_uuid(char.uuid)
                char_tag = f" [{char_label}]" if char_label else ""
                props = ",".join(char.properties)
                print(f"  Char {char.uuid} (handle=0x{char.handle:04X}, props=[{props}]){char_tag}")
                if args.read_all and "read" in char.properties:
                    try:
                        val = bytes(await client.read_gatt_char(char.uuid))
                        print(f"    Value: {format_value(val)}")
                    except Exception as exc:
                        print(f"    Read error: {type(exc).__name__}: {exc}")
                for desc in char.descriptors:
                    print(f"    Desc {desc.uuid} (handle=0x{desc.handle:04X})")
    return 0


def decode_sig_weight_measurement(data: bytes) -> str | None:
    """Decode standard Bluetooth SIG Weight Measurement (0x2A9D)."""
    if len(data) < 3:
        return None
    flags = data[0]
    is_imperial = bool(flags & 0x01)
    has_ts = bool(flags & 0x02)
    has_user = bool(flags & 0x04)
    has_bmi_height = bool(flags & 0x08)

    raw_weight = int.from_bytes(data[1:3], "little")
    unit = "lb" if is_imperial else "kg"
    weight_val = raw_weight * (0.01 if is_imperial else 0.005)
    parts = [f"{weight_val:.2f} {unit}"]

    idx = 3
    if has_ts and len(data) >= idx + 7:
        yr = int.from_bytes(data[idx : idx + 2], "little")
        mo, dy, hr, mn, sc = data[idx + 2 : idx + 7]
        parts.append(f"ts={yr:04d}-{mo:02d}-{dy:02d} {hr:02d}:{mn:02d}:{sc:02d}")
        idx += 7
    if has_user and len(data) >= idx + 1:
        parts.append(f"user={data[idx]}")
        idx += 1
    if has_bmi_height and len(data) >= idx + 4:
        bmi = int.from_bytes(data[idx : idx + 2], "little") * 0.1
        height_raw = int.from_bytes(data[idx + 2 : idx + 4], "little")
        height_unit = "in" if is_imperial else "m"
        height_val = height_raw * (0.1 if is_imperial else 0.001)
        parts.append(f"BMI={bmi:.1f}")
        parts.append(f"height={height_val:.3f}{height_unit}")
    return "SIG 0x2A9D: " + ", ".join(parts)


def decode_ucp_response(data: bytes) -> str:
    """Decode Bluetooth SIG User Control Point (0x2A9F) response."""
    if len(data) >= 3 and data[0] == 0x20:
        req_op = data[1]
        status = data[2]
        status_names = {
            1: "Success",
            2: "OpCode Not Supported",
            3: "Invalid Parameter",
            4: "Operation Failed",
            5: "User Not Authorized",
        }
        extra = f" data={data[3:].hex(' ')}" if len(data) > 3 else ""
        return (
            f"UCP Response(req=0x{req_op:02X}, "
            f"status={status_names.get(status, str(status))}{extra})"
        )
    return f"UCP raw={data.hex(' ')}"


def decode_racp_response(data: bytes) -> str:
    """Decode Bluetooth SIG Record Access Control Point (0x2A52) response."""
    if len(data) >= 4 and data[0] == 0x05:
        count = int.from_bytes(data[2:4], "little")
        return f"RACP Number of Stored Records: {count}"
    if len(data) >= 4 and data[0] == 0x06:
        req_op = data[2]
        resp_code = data[3]
        codes = {
            1: "Success",
            2: "OpCode Not Supported",
            3: "Invalid Operator",
            4: "Operator Not Supported",
            5: "Invalid Operand",
            6: "No Records Found",
            7: "Abort Unsuccessful",
            8: "Procedure Not Completed",
            9: "Operand Not Supported",
        }
        return f"RACP Response(req=0x{req_op:02X}, status={codes.get(resp_code, str(resp_code))})"
    return f"RACP raw={data.hex(' ')}"


async def cmd_listen(args: argparse.Namespace) -> int:
    target = await resolve_target(args.address, args.name, args.scan_timeout, adapter=args.adapter)
    async with connect_client(target, args.timeout, args.adapter) as client:
        print(f"Connected: {client.is_connected}")
        await maybe_pair(client, args.pair)

        subscribed: list[str] = []

        def make_handler(char_uuid: str):
            def on_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
                ts = time.strftime("%H:%M:%S")
                raw = bytes(data)
                lbl = label_uuid(char_uuid) or char_uuid
                extra = ""
                if char_uuid.lower() == WEIGHT_MEASUREMENT_UUID:
                    decoded = decode_sig_weight_measurement(raw)
                    if decoded:
                        extra = f" | {decoded}"
                print(f"[{ts}] NOTIFY {lbl}: {raw.hex(' ')}{extra}")

            return on_notify

        for service in client.services:
            for char in service.characteristics:
                if "notify" in char.properties or "indicate" in char.properties:
                    try:
                        await client.start_notify(char.uuid, make_handler(char.uuid))
                        subscribed.append(char.uuid)
                    except Exception as exc:
                        print(f"  Failed to subscribe {char.uuid}: {type(exc).__name__}: {exc}")

        print(
            f"Subscribed to {len(subscribed)} notify/indicate characteristic(s). "
            f"Listening for {args.duration:.0f}s..."
        )
        await asyncio.sleep(args.duration)

        for cuuid in subscribed:
            with contextlib.suppress(Exception):
                await client.stop_notify(cuuid)
    return 0


async def cmd_pair_probe(args: argparse.Namespace) -> int:
    key_bytes = bytes.fromhex(args.key.replace(" ", ""))
    if len(key_bytes) != 16:
        raise ValueError(f"--key must be exactly 16 bytes (32 hex chars), got {len(key_bytes)}")

    target = await resolve_target(args.address, args.name, args.scan_timeout, adapter=args.adapter)
    async with connect_client(target, args.timeout, args.adapter) as client:
        print(f"Connected: {client.is_connected}")
        await maybe_pair(client, args.pair)

        unlock_char = None
        for service in client.services:
            for char in service.characteristics:
                if char.uuid.lower() == OMRON_UNLOCK_CHAR_UUID:
                    unlock_char = char
                    break

        if unlock_char is None:
            print(
                f"Omron unlock characteristic {OMRON_UNLOCK_CHAR_UUID} was NOT found.\n"
                "Run `inspect --read-all` to see which services/characteristics this model exposes."
            )
            return 1

        print(f"Found Omron unlock characteristic: {unlock_char.uuid} ({unlock_char.properties})")
        events: asyncio.Queue[bytes] = asyncio.Queue()

        def on_unlock_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            raw = bytes(data)
            print(f"  <- Unlock RX: {raw.hex(' ')}")
            events.put_nowait(raw)

        await client.start_notify(unlock_char.uuid, on_unlock_notify)

        opcode = 0x02 if args.mode == "pair" else 0x01
        payload = bytes([opcode]) + key_bytes
        if not args.send:
            print(
                f"[DRY-RUN] Would write {args.mode} payload ({len(payload)} bytes) to "
                f"{unlock_char.uuid}: {payload.hex(' ')}\n"
                "Pass --send to actually transmit this command."
            )
            return 0

        print(f"  -> Writing {args.mode} payload: {payload.hex(' ')}")
        await client.write_gatt_char(unlock_char.uuid, payload, response=True)
        try:
            resp = await asyncio.wait_for(events.get(), timeout=5.0)
            print(f"Received response: {resp.hex(' ')}")
        except TimeoutError:
            print("Timed out waiting for unlock characteristic notification.")
        finally:
            await client.stop_notify(unlock_char.uuid)
    return 0


async def cmd_sync_test(args: argparse.Namespace) -> int:
    """Test UDS User Control Point (0x2A9F) + RACP (0x2A52) record retrieval."""
    target = await resolve_target(args.address, args.name, args.scan_timeout, adapter=args.adapter)
    async with connect_client(target, args.timeout, args.adapter) as client:
        print(f"Connected: {client.is_connected} (address={client.address})")
        await maybe_pair(client, args.pair)

        # Check encryption status by reading User Index (0x2A9A)
        try:
            uidx = bytes(await client.read_gatt_char(USER_INDEX_CHAR_UUID))
            print(f"Encryption/bond OK! User Index (0x2A9A) = {uidx.hex(' ')}")
        except Exception as exc:
            print(
                f"Read 0x2A9A failed ({type(exc).__name__}: {exc}).\n"
                "  If this says 'Insufficient Encryption', pair the scale first in macOS\n"
                "  System Settings -> Bluetooth (or put scale in -P- mode and retry)."
            )

        events: asyncio.Queue[tuple[str, bytes]] = asyncio.Queue()

        def make_cb(label: str):
            def cb(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
                raw = bytes(data)
                ts = time.strftime("%H:%M:%S")
                decoded = ""
                if label == WEIGHT_MEASUREMENT_UUID:
                    decoded = f" | {decode_sig_weight_measurement(raw) or ''}"
                elif label == UCP_CHAR_UUID:
                    decoded = f" | {decode_ucp_response(raw)}"
                elif label == RACP_CHAR_UUID:
                    decoded = f" | {decode_racp_response(raw)}"
                print(f"[{ts}] {label_uuid(label) or label}: {raw.hex(' ')}{decoded}")
                events.put_nowait((label, raw))

            return cb

        sub_chars = (
            UCP_CHAR_UUID,
            WEIGHT_MEASUREMENT_UUID,
            BODY_COMP_MEASUREMENT_UUID,
            RACP_CHAR_UUID,
            OMRON_BODY_COMP_UUID,
            OMRON_ALT_CTRL_UUID,
        )
        subscribed: list[str] = []
        for cuuid in sub_chars:
            try:
                await client.start_notify(cuuid, make_cb(cuuid))
                subscribed.append(cuuid)
            except Exception as exc:
                print(f"  Subscribe {label_uuid(cuuid) or cuuid} failed: {exc}")

        if not args.send:
            print(
                f"\n[DRY-RUN] Subscribed to {len(subscribed)} characteristic(s).\n"
                f"Would send UCP Consent (user={args.user}, consent=0x{args.consent:04X}) "
                "to 0x2A9F and RACP Report All (0x01 0x01) to 0x2A52.\n"
                "Pass --send to execute."
            )
            await asyncio.sleep(args.listen_sec)
        else:
            if args.register:
                reg_cmd = bytes([0x01]) + args.consent.to_bytes(2, "little")
                print(f"\n-> Writing UCP Register New User to 0x2A9F: {reg_cmd.hex(' ')}")
                await client.write_gatt_char(UCP_CHAR_UUID, reg_cmd, response=True)
                await asyncio.sleep(1.5)

            # 1. Select user via UCP Consent: 0x02 <user_index> <consent_u16_le>
            ucp_cmd = bytes([0x02, args.user]) + args.consent.to_bytes(2, "little")
            print(f"\n-> Writing UCP Consent to 0x2A9F: {ucp_cmd.hex(' ')}")
            await client.write_gatt_char(UCP_CHAR_UUID, ucp_cmd, response=True)
            await asyncio.sleep(1.5)

            with contextlib.suppress(Exception):
                uidx = bytes(await client.read_gatt_char(USER_INDEX_CHAR_UUID))
                print(f"User Index (0x2A9A) after Consent = {uidx.hex(' ')}")

            # 1b. Sync Current Time (0x2A2B)
            now = datetime.datetime.now()
            cts_payload = now.year.to_bytes(2, "little") + bytes(
                [
                    now.month,
                    now.day,
                    now.hour,
                    now.minute,
                    now.second,
                    now.isoweekday(),
                    0,
                    1,
                ]
            )
            print(f"-> Writing Current Time (0x2A2B): {cts_payload.hex(' ')}")
            try:
                await client.write_gatt_char(CURRENT_TIME_CHAR_UUID, cts_payload, response=True)
                await asyncio.sleep(0.5)
            except Exception as exc:
                print(f"Current Time write failed ({type(exc).__name__}: {exc})")

            # 1c. Read back UDS user fields (DOB, Gender, Height)
            for label, cuuid in (
                ("DOB (0x2A85)", DOB_CHAR_UUID),
                ("Gender (0x2A8C)", GENDER_CHAR_UUID),
                ("Height (0x2A8E)", HEIGHT_CHAR_UUID),
            ):
                try:
                    val = bytes(await client.read_gatt_char(cuuid))
                    print(f"  {label} = {val.hex(' ')}")
                except Exception as exc:
                    print(f"  {label} read failed: {exc}")

            # 1b. Sync Current Time (0x2A2B)
            now = datetime.datetime.now()
            cts_payload = now.year.to_bytes(2, "little") + bytes(
                [
                    now.month,
                    now.day,
                    now.hour,
                    now.minute,
                    now.second,
                    now.isoweekday(),
                    0,
                    1,
                ]
            )
            print(f"-> Writing Current Time (0x2A2B): {cts_payload.hex(' ')}")
            try:
                await client.write_gatt_char(CURRENT_TIME_CHAR_UUID, cts_payload, response=True)
                await asyncio.sleep(0.5)
            except Exception as exc:
                print(f"Current Time write failed ({type(exc).__name__}: {exc})")

            # 1c. Read back UDS user fields (DOB, Gender, Height)
            for label, cuuid in (
                ("DOB (0x2A85)", DOB_CHAR_UUID),
                ("Gender (0x2A8C)", GENDER_CHAR_UUID),
                ("Height (0x2A8E)", HEIGHT_CHAR_UUID),
            ):
                try:
                    val = bytes(await client.read_gatt_char(cuuid))
                    print(f"  {label} = {val.hex(' ')}")
                except Exception as exc:
                    print(f"  {label} read failed: {exc}")

            # 2. Query record count via RACP: 0x04 0x01 (Report Number of Stored Records, All)
            racp_count = bytes([0x04, 0x01])
            print(f"-> Writing RACP Count (All) to 0x2A52: {racp_count.hex(' ')}")
            try:
                await client.write_gatt_char(RACP_CHAR_UUID, racp_count, response=True)
                await asyncio.sleep(1.5)
            except Exception as exc:
                print(f"RACP Count failed ({type(exc).__name__}: {exc})")

            # 3. Request all stored records via RACP: 0x01 0x01
            racp_all = bytes([0x01, 0x01])
            print(f"-> Writing RACP Report All to 0x2A52: {racp_all.hex(' ')}")
            await client.write_gatt_char(RACP_CHAR_UUID, racp_all, response=True)
            print(f"Waiting {args.listen_sec:.0f}s for measurement indications...")
            await asyncio.sleep(args.listen_sec)

        for cuuid in subscribed:
            with contextlib.suppress(Exception):
                await client.stop_notify(cuuid)
    return 0


def wlp_bcc(data: bytes) -> int:
    acc = 0
    for b in data:
        acc ^= b
    return acc


def wlp_seal(body: bytes) -> bytes:
    return body + bytes([wlp_bcc(body)])


def wlp_read_field(record: bytes, offset: int, size: int, start_bit: int, bit_size: int) -> int:
    val = int.from_bytes(record[offset : offset + size], "big")
    return (val >> start_bit) & ((1 << bit_size) - 1)


def wlp_decode_record_703t(record: bytes) -> dict[str, object] | None:
    if len(record) < WLP_RECORD_SIZE_703T:
        return None
    if all(b == 0xFF for b in record[:WLP_RECORD_SIZE_703T]) or all(
        b == 0x00 for b in record[:WLP_RECORD_SIZE_703T]
    ):
        return None
    raw_weight = wlp_read_field(record, 26, 2, 4, 12)
    if raw_weight == 0:
        return None
    year = 2000 + wlp_read_field(record, 7, 1, 0, 6)
    month = wlp_read_field(record, 11, 1, 0, 4)
    day = wlp_read_field(record, 12, 1, 3, 5)
    hour = wlp_read_field(record, 12, 2, 6, 5)
    minute = wlp_read_field(record, 9, 1, 0, 6)
    second = wlp_read_field(record, 13, 1, 0, 6)
    try:
        ts = datetime.datetime(year, month, day, hour, minute, second)
    except ValueError:
        return None
    body_fat_raw = wlp_read_field(record, 2, 2, 6, 10)
    visceral_raw = wlp_read_field(record, 2, 2, 0, 6)
    bmr_raw = wlp_read_field(record, 4, 2, 4, 12)
    muscle_raw = wlp_read_field(record, 6, 2, 6, 10)
    bmi_raw = wlp_read_field(record, 8, 2, 6, 10)
    age_raw = wlp_read_field(record, 10, 1, 0, 7)
    return {
        "timestamp": ts.isoformat(sep=" "),
        "weight_kg": round(raw_weight * 0.05, 2),
        "body_fat_pct": round(body_fat_raw * 0.1, 1) if body_fat_raw else None,
        "skeletal_muscle_pct": round(muscle_raw * 0.1, 1) if muscle_raw else None,
        "bmi": round(bmi_raw * 0.1, 1) if bmi_raw else None,
        "bmr_kcal": bmr_raw or None,
        "visceral_fat": round(visceral_raw * 0.5, 1) if visceral_raw else None,
        "body_age": age_raw or None,
    }


def wlp_parse_response(frame: bytes) -> tuple[int, int, bytes, int] | None:
    if len(frame) < 8:
        return None
    declared_len = frame[0]
    if declared_len < 8 or declared_len > len(frame):
        return None
    exact = frame[:declared_len]
    if wlp_bcc(exact) != 0:
        return None
    resp_type = (exact[1] << 8) | exact[2]
    addr = (exact[3] << 8) | exact[4]
    declared_payload = exact[5]
    result = exact[-2]
    available = declared_len - 8
    data = (
        bytes([0xFF] * declared_payload)
        if declared_payload > available
        else exact[6 : 6 + declared_payload]
    )
    return resp_type, addr, data, result


async def cmd_wlp_sync(args: argparse.Namespace) -> int:
    """Pair/unlock and read KRD-703T EEPROM records via Omron WLP (ecbe3980)."""
    key_path = Path(args.key_file)
    key_bytes: bytes | None = None
    if args.key:
        key_bytes = bytes.fromhex(args.key.replace(" ", ""))
    elif key_path.exists():
        key_bytes = bytes.fromhex(key_path.read_text().strip())
    if key_bytes is not None and len(key_bytes) != 16:
        raise ValueError(f"Pairing key must be 16 bytes, got {len(key_bytes)}")

    target = await resolve_target(args.address, args.name, args.scan_timeout, adapter=args.adapter)
    async with connect_client(target, args.timeout, args.adapter) as client:
        print(f"Connected: {client.is_connected} (address={client.address})")
        await maybe_pair(client, args.pair)

        unlock_q: asyncio.Queue[bytes] = asyncio.Queue()
        rx_q: asyncio.Queue[bytes] = asyncio.Queue()
        rx_buf: list[bytes | None] = [None] * len(WLP_RX_CHARS)

        def on_unlock(_s: BleakGATTCharacteristic, data: bytearray) -> None:
            unlock_q.put_nowait(bytes(data))

        def make_rx_cb(idx: int):
            def on_rx(_s: BleakGATTCharacteristic, data: bytearray) -> None:
                rx_buf[idx] = bytes(data)
                first = rx_buf[0]
                if first is None or not first:
                    return
                needed_channels = (first[0] + 15) // 16
                if needed_channels < 1 or needed_channels > len(WLP_RX_CHARS):
                    return
                if all(rx_buf[i] is not None for i in range(needed_channels)):
                    assembled = b"".join(rx_buf[i] or b"" for i in range(needed_channels))
                    for i in range(len(rx_buf)):
                        rx_buf[i] = None
                    rx_q.put_nowait(assembled)

            return on_rx

        await client.start_notify(OMRON_UNLOCK_CHAR_UUID, on_unlock)
        for idx, cuuid in enumerate(WLP_RX_CHARS):
            await client.start_notify(cuuid, make_rx_cb(idx))

        async def program_new_key() -> bytes:
            print("Entering WLP key-programming mode (scale must have -P- blinking)...")
            await client.write_gatt_char(
                OMRON_UNLOCK_CHAR_UUID, bytes([0x02]) + bytes(16), response=True
            )
            ack = await asyncio.wait_for(unlock_q.get(), timeout=8.0)
            if len(ack) < 2 or ((ack[0] << 8) | ack[1]) != 0x8200:
                raise RuntimeError(f"Key programming rejected: {ack.hex(' ')}")
            new_key = os.urandom(16)
            print("Writing new 16-byte WLP pairing key...")
            await client.write_gatt_char(
                OMRON_UNLOCK_CHAR_UUID, bytes([0x00]) + new_key, response=True
            )
            ack2 = await asyncio.wait_for(unlock_q.get(), timeout=8.0)
            if len(ack2) < 2 or ((ack2[0] << 8) | ack2[1]) != 0x8000:
                raise RuntimeError(f"Write key failed: {ack2.hex(' ')}")
            key_path.write_text(new_key.hex() + "\n")
            key_path.chmod(0o600)
            print(f"WLP pairing key saved to {key_path}")
            return new_key

        if args.pair_wlp or key_bytes is None:
            key_bytes = await program_new_key()
        else:
            print("Unlocking scale with stored WLP key...")
            await client.write_gatt_char(
                OMRON_UNLOCK_CHAR_UUID, bytes([0x01]) + key_bytes, response=True
            )
            ack = await asyncio.wait_for(unlock_q.get(), timeout=8.0)
            if len(ack) < 2 or ((ack[0] << 8) | ack[1]) != 0x8100:
                print(f"Unlock rejected ({ack.hex(' ')}); attempting key programming...")
                key_bytes = await program_new_key()
            else:
                print("WLP Unlock OK!")

        async def send_wlp(cmd: bytes) -> tuple[int, int, bytes, int]:
            for i in range(len(rx_buf)):
                rx_buf[i] = None
            for idx in range(0, len(cmd), 16):
                ch_idx = idx // 16
                await client.write_gatt_char(
                    WLP_TX_CHARS[ch_idx], cmd[idx : idx + 16], response=True
                )
            while True:
                raw_frame = await asyncio.wait_for(rx_q.get(), timeout=8.0)
                parsed = wlp_parse_response(raw_frame)
                if parsed is not None:
                    return parsed

        async def read_eeprom(addr: int, length: int) -> bytes:
            out = bytearray()
            cursor = 0
            while cursor < length:
                chunk = min(WLP_MAX_READ_BLOCK, length - cursor)
                cur_addr = addr + cursor
                cmd = wlp_seal(
                    bytes([0x08, 0x01, 0x00, (cur_addr >> 8) & 0xFF, cur_addr & 0xFF, chunk, 0x00])
                )
                rtype, _raddr, data, _res = await send_wlp(cmd)
                if rtype != 0x8100:
                    raise RuntimeError(
                        f"EEPROM read failed at 0x{cur_addr:04X}: type=0x{rtype:04X}"
                    )
                accepted = min(chunk, len(data))
                out.extend(data[:accepted])
                if accepted < chunk:
                    out.extend(b"\xff" * (chunk - accepted))
                cursor += chunk
            return bytes(out)

        async def write_eeprom(addr: int, data: bytes) -> None:
            if len(data) == 0 or len(data) > WLP_MAX_READ_BLOCK:
                raise ValueError(f"EEPROM write block must be 1..{WLP_MAX_READ_BLOCK} bytes")
            body = (
                bytes(
                    [
                        len(data) + 8,
                        0x01,
                        0xC0,
                        (addr >> 8) & 0xFF,
                        addr & 0xFF,
                        len(data),
                    ]
                )
                + data
                + b"\x00"
            )
            cmd = wlp_seal(body)
            rtype, raddr, _rdata, res = await send_wlp(cmd)
            if rtype != 0x81C0 or raddr != addr:
                raise RuntimeError(
                    f"EEPROM write failed at 0x{addr:04X}: type=0x{rtype:04X} res=0x{res:02X}"
                )

        start_cmd = wlp_seal(bytes([0x08, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00]))
        rtype, _, _, _ = await send_wlp(start_cmd)
        if rtype != 0x8000:
            raise RuntimeError(f"startTransmission failed: type=0x{rtype:04X}")
        print("WLP session started!")

        index_block = await read_eeprom(0x01A0, 8)
        print(f"Index block (0x01A0): {index_block.hex(' ')}")
        if args.dump_header:
            header = await read_eeprom(0x0000, 0x02C0)
            print("\n=== EEPROM Header (0x0000 - 0x02BF) ===")
            for off in range(0, len(header), 16):
                row = header[off : off + 16]
                if all(b in (0x00, 0xFF) for b in row):
                    continue
                print(f"  0x{off:04X}: {row.hex(' ')}")
        slots = [args.slot - 1] if args.slot else list(range(4))
        for slot in slots:
            raw_slot = await read_eeprom(
                WLP_SLOT_BASES_703T[slot], WLP_RECORD_SIZE_703T * WLP_RECORDS_PER_SLOT
            )
            records = []
            for idx in range(WLP_RECORDS_PER_SLOT):
                rec_bytes = raw_slot[idx * WLP_RECORD_SIZE_703T : (idx + 1) * WLP_RECORD_SIZE_703T]
                decoded = wlp_decode_record_703t(rec_bytes)
                if decoded is not None:
                    decoded["raw_hex"] = rec_bytes.hex(" ")
                    records.append(decoded)
            records.sort(key=lambda r: str(r["timestamp"]))
            print(f"\n--- User Slot {slot + 1}: {len(records)} record(s) ---")
            for rec in records:
                print(
                    f"  {rec['timestamp']} | {rec['weight_kg']:.2f} kg | "
                    f"BF={rec['body_fat_pct']}% | Muscle={rec['skeletal_muscle_pct']}% | "
                    f"BMI={rec['bmi']} | BMR={rec['bmr_kcal']} kcal | "
                    f"VFat={rec['visceral_fat']} | Age={rec['body_age']}"
                )
                if args.raw_records:
                    print(f"    RAW(48B): {rec['raw_hex']}")

        end_cmd = wlp_seal(bytes([0x08, 0x0F, 0x00, 0x00, 0x00, 0x00, 0x00]))
        if args.clear_unread:
            updated_index = bytearray(index_block)
            for slot in slots:
                if updated_index[4 + slot] != 0x00:
                    updated_index[4 + slot] = 0x80
            print(f"\nClearing unread flags at 0x0230: {bytes(updated_index).hex(' ')}")
            await write_eeprom(0x0230, bytes(updated_index))
            verify_index = await read_eeprom(0x01A0, 8)
            print(f"Verified index block (0x01A0): {verify_index.hex(' ')}")
        await send_wlp(end_cmd)
        print("\nWLP session closed cleanly.")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Omron 703T (HBF-703T / KRD-703T) BLE Investigation Prototype CLI"
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_scan = sub.add_parser("scan", help="Scan nearby BLE devices for Omron / scale candidates")
    p_scan.add_argument("--timeout", type=float, default=15.0, help="Scan duration in seconds")
    p_scan.add_argument("--all", action="store_true", help="Include unnamed non-matching devices")
    p_scan.add_argument("--adapter", default=None, help="Optional BLE adapter (e.g. hci1 on Linux)")

    for name_cmd, help_text in (
        ("inspect", "Connect and dump all GATT services, characteristics, and descriptors"),
        ("listen", "Connect and subscribe to all notify/indicate characteristics"),
        ("pair-probe", "Probe Omron proprietary pairing/unlock characteristic"),
        ("sync-test", "Test UDS User Control Point (0x2A9F) + RACP (0x2A52) record sync"),
        ("wlp-sync", "Pair/unlock and read KRD-703T records via Omron WLP (ecbe3980)"),
    ):
        p = sub.add_parser(name_cmd, help=help_text)
        p.add_argument("--address", default=None, help="Explicit BLE address or macOS UUID")
        p.add_argument("--name", default=None, help="Optional advertised name substring filter")
        p.add_argument("--adapter", default=None, help="Optional BLE adapter (e.g. hci1 on Linux)")
        p.add_argument("--scan-timeout", type=float, default=15.0, help="Scan timeout in seconds")
        p.add_argument("--timeout", type=float, default=15.0, help="BLE connect/op timeout")
        p.add_argument("--pair", action="store_true", help="Attempt OS-level client.pair()")

        if name_cmd == "inspect":
            p.add_argument(
                "--read-all",
                action="store_true",
                help="Attempt to read every readable characteristic",
            )
        elif name_cmd == "listen":
            p.add_argument(
                "--duration",
                type=float,
                default=30.0,
                help="How long to listen for notifications (seconds)",
            )
        elif name_cmd == "pair-probe":
            p.add_argument(
                "--mode",
                choices=("pair", "unlock"),
                default="pair",
                help="Send 0x02 (pair) or 0x01 (unlock) prefix before 16-byte key",
            )
            p.add_argument(
                "--key",
                default="00112233445566778899aabbccddeeff",
                help="16-byte hex key (32 hex chars)",
            )
            p.add_argument(
                "--send",
                action="store_true",
                help="Actually write the pairing/unlock command (dry-run if omitted)",
            )
        elif name_cmd == "sync-test":
            p.add_argument("--user", type=int, default=1, help="User slot index (1-4, default: 1)")
            p.add_argument(
                "--consent",
                type=lambda v: int(v, 0),
                default=0x0000,
                help="4-digit UCP consent code (default: 0x0000)",
            )
            p.add_argument(
                "--register",
                action="store_true",
                help="Send UCP Register New User (0x01) before Consent (0x02)",
            )
            p.add_argument(
                "--listen-sec",
                type=float,
                default=10.0,
                help="Seconds to wait for indications after RACP command",
            )
            p.add_argument(
                "--send",
                action="store_true",
                help="Actually write UCP/RACP commands (dry-run if omitted)",
            )
        elif name_cmd == "wlp-sync":
            p.add_argument(
                "--key",
                default=None,
                help="Optional 16-byte hex pairing key (32 hex chars)",
            )
            p.add_argument(
                "--key-file",
                default=".omron_wlp_key.hex",
                help="Path to store/load 16-byte hex pairing key",
            )
            p.add_argument(
                "--pair-wlp",
                action="store_true",
                help="Force programming a new 16-byte WLP pairing key (requires -P- mode)",
            )
            p.add_argument(
                "--slot",
                type=int,
                choices=(1, 2, 3, 4),
                default=None,
                help="Read only a specific user slot (1-4); default reads all 4 slots",
            )
            p.add_argument(
                "--dump-header",
                action="store_true",
                help="Dump non-empty EEPROM settings region (0x0000-0x02BF)",
            )
            p.add_argument(
                "--raw-records",
                action="store_true",
                help="Print raw 48-byte hex for each decoded record",
            )
            p.add_argument(
                "--clear-unread",
                action="store_true",
                help="Clear per-slot unread flags (write 0x80 to 0x0230+4..7) after readout",
            )

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    handlers = {
        "scan": cmd_scan,
        "inspect": cmd_inspect,
        "listen": cmd_listen,
        "pair-probe": cmd_pair_probe,
        "sync-test": cmd_sync_test,
        "wlp-sync": cmd_wlp_sync,
    }
    try:
        return asyncio.run(handlers[args.command](args))
    except KeyboardInterrupt:
        print("\nInterrupted.", file=sys.stderr)
        return 130
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

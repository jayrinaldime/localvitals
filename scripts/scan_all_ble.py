#!/usr/bin/env python3
"""Scan and log all nearby BLE devices every N seconds for a specified duration."""

from __future__ import annotations

import argparse
import asyncio
import sys
import time
from dataclasses import dataclass, field

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

TARGET_NAME = "HK13_XXXX"
TARGET_MAC = "AA:BB:CC:DD:EE:FF"


@dataclass
class SeenSummary:
    address: str
    names: set[str] = field(default_factory=set)
    best_rssi: int = -999
    cycles_seen: int = 0
    last_mfg: str = ""
    is_target: bool = False


def mac_variants(mac: str) -> tuple[bytes, bytes]:
    raw = bytes.fromhex(mac.replace(":", "").replace("-", "").strip())
    return raw, raw[::-1]


def format_mfg(mfg: dict[int, bytes]) -> str:
    if not mfg:
        return "-"
    return ", ".join(f"0x{cid:04X}:{data.hex()}" for cid, data in mfg.items())


def is_target_device(
    device: BLEDevice,
    adv: AdvertisementData,
    target_name: str,
    target_mac: str,
    mac_fwd: bytes,
    mac_rev: bytes,
) -> bool:
    for n in (device.name, adv.local_name):
        if n and target_name and target_name.lower() in n.lower():
            return True
    if device.address and target_mac and device.address.lower() == target_mac.lower():
        return True
    for blob in list(adv.manufacturer_data.values()) + list(adv.service_data.values()):
        if mac_fwd in blob or mac_rev in blob:
            return True
    return False


async def scan_window(window_sec: float) -> dict[str, tuple[BLEDevice, AdvertisementData]]:
    seen: dict[str, tuple[BLEDevice, AdvertisementData]] = {}

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        seen[device.address] = (device, adv)

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    await asyncio.sleep(window_sec)
    await scanner.stop()
    return seen


async def run(args: argparse.Namespace) -> int:
    mac_fwd, mac_rev = mac_variants(args.target_mac)
    start_time = time.monotonic()
    end_time = start_time + args.duration
    summary: dict[str, SeenSummary] = {}

    print(
        f"Scanning ALL BLE devices every {args.interval:.0f}s for {args.duration:.0f}s "
        f"(highlighting name='{args.target_name}' / mac='{args.target_mac}')..."
    )

    cycle = 0
    while True:
        remaining = end_time - time.monotonic()
        if remaining <= 0:
            break
        cycle += 1
        window = min(args.interval, remaining)
        ts = time.strftime("%H:%M:%S")
        devices = await scan_window(window)

        # Sort by RSSI descending (strongest signal first)
        ordered = sorted(devices.values(), key=lambda pair: pair[1].rssi, reverse=True)
        print(f"\n=== [{ts}] Cycle {cycle} ({window:.1f}s) — {len(ordered)} device(s) ===")
        for device, adv in ordered:
            name = adv.local_name or device.name or "<unnamed>"
            mfg = format_mfg(adv.manufacturer_data)
            target = is_target_device(
                device, adv, args.target_name, args.target_mac, mac_fwd, mac_rev
            )
            tag = "  <<< TARGET WATCH" if target else ""
            if not args.named_only or name != "<unnamed>" or target:
                print(f"  {adv.rssi:>4d} dBm | {device.address:<36} | {name:<24} | mfg={mfg}{tag}")

            entry = summary.get(device.address)
            if entry is None:
                entry = SeenSummary(address=device.address)
                summary[device.address] = entry
            if name != "<unnamed>":
                entry.names.add(name)
            entry.best_rssi = max(entry.best_rssi, adv.rssi)
            entry.cycles_seen += 1
            entry.last_mfg = mfg
            entry.is_target = entry.is_target or target

    print(f"\n=== Summary ({cycle} cycle(s), {len(summary)} unique device(s)) ===")
    for entry in sorted(summary.values(), key=lambda e: (not e.is_target, -e.best_rssi)):
        names_str = ", ".join(sorted(entry.names)) if entry.names else "<unnamed>"
        if args.named_only and names_str == "<unnamed>" and not entry.is_target:
            continue
        tag = "  <<< TARGET WATCH" if entry.is_target else ""
        print(
            f"  seen={entry.cycles_seen:>2d}/{cycle} | best={entry.best_rssi:>4d} dBm | "
            f"{entry.address:<36} | {names_str:<24} | mfg={entry.last_mfg}{tag}"
        )
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Scan all nearby BLE devices every N seconds for a specified duration."
    )
    parser.add_argument(
        "--interval",
        type=float,
        default=10.0,
        help="Seconds per scan cycle (default: 10)",
    )
    parser.add_argument(
        "--duration",
        type=float,
        default=30.0,
        help="Total scan duration in seconds (default: 30)",
    )
    parser.add_argument(
        "--named-only",
        action="store_true",
        help="Only print devices that advertise a name (always shows target watch)",
    )
    parser.add_argument(
        "--target-name", default=TARGET_NAME, help=f"Highlight name (default: {TARGET_NAME})"
    )
    parser.add_argument(
        "--target-mac", default=TARGET_MAC, help=f"Highlight MAC (default: {TARGET_MAC})"
    )
    args = parser.parse_args()

    try:
        sys.exit(asyncio.run(run(args)))
    except KeyboardInterrupt:
        print("\nStopped.")
        sys.exit(0)
    except Exception as exc:
        print(f"BLE scan error: {exc}", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()

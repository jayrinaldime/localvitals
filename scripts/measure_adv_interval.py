#!/usr/bin/env python3
"""Continuously scan for HK13_XXXX advertisements without scanner restarts and measure exact intervals."""

from __future__ import annotations

import argparse
import asyncio
import csv
import statistics
import sys
import time
from pathlib import Path

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

DEFAULT_NAME = "HK13_XXXX"
DEFAULT_MAC = "AA:BB:CC:DD:EE:FF"
DEFAULT_DURATION = 600.0  # 10 minutes


def mac_variants(mac: str) -> tuple[bytes, bytes]:
    raw = bytes.fromhex(mac.replace(":", "").replace("-", "").strip())
    return raw, raw[::-1]


def format_mfg(mfg: dict[int, bytes]) -> str:
    if not mfg:
        return "-"
    return ";".join(f"0x{cid:04X}:{data.hex()}" for cid, data in mfg.items())


def is_target(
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


def print_stats(deltas: list[float], total_packets: int, elapsed: float, header: str) -> None:
    print(f"\n=== {header} (elapsed={elapsed:.1f}s, packets={total_packets}) ===", flush=True)
    if not deltas:
        print("  Not enough packets yet to compute intervals.", flush=True)
        return
    sorted_d = sorted(deltas)
    p90_idx = min(len(sorted_d) - 1, int(0.90 * len(sorted_d)))
    print(f"  Min interval   : {min(deltas):.3f} s ({min(deltas) * 1000:.0f} ms)", flush=True)
    print(
        f"  Median interval: {statistics.median(deltas):.3f} s ({statistics.median(deltas) * 1000:.0f} ms)",
        flush=True,
    )
    print(
        f"  Mean interval  : {statistics.mean(deltas):.3f} s ({statistics.mean(deltas) * 1000:.0f} ms)",
        flush=True,
    )
    print(
        f"  P90 interval   : {sorted_d[p90_idx]:.3f} s ({sorted_d[p90_idx] * 1000:.0f} ms)",
        flush=True,
    )
    print(f"  Max interval   : {max(deltas):.3f} s ({max(deltas) * 1000:.0f} ms)", flush=True)
    if len(deltas) >= 2:
        print(f"  Std dev        : {statistics.stdev(deltas):.3f} s", flush=True)
    rate_per_min = (total_packets / elapsed) * 60.0 if elapsed > 0 else 0.0
    print(f"  Observed rate  : {rate_per_min:.2f} packets/min", flush=True)


async def run(args: argparse.Namespace) -> int:
    mac_fwd, mac_rev = mac_variants(args.mac)
    start_mono = time.monotonic()
    last_mono: float | None = None
    deltas: list[float] = []
    packet_count = 0

    csv_path = Path(args.output)
    csv_file = csv_path.open("w", newline="", encoding="utf-8")
    writer = csv.writer(csv_file)
    writer.writerow(
        ["packet_num", "wall_time", "elapsed_s", "delta_s", "rssi_dbm", "address", "name", "mfg"]
    )

    print(
        f"Starting continuous BLE scan for '{args.name}' / {args.mac} "
        f"for {args.duration:.0f}s ({args.duration / 60:.1f} min)...",
        flush=True,
    )
    print(f"Logging packets to: {csv_path.resolve()}", flush=True)

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        nonlocal last_mono, packet_count
        if not is_target(device, adv, args.name, args.mac, mac_fwd, mac_rev):
            return
        now_mono = time.monotonic()
        elapsed = now_mono - start_mono
        delta = (now_mono - last_mono) if last_mono is not None else None
        last_mono = now_mono
        packet_count += 1
        if delta is not None:
            deltas.append(delta)

        now_wall = time.strftime("%H:%M:%S") + f".{int((time.time() % 1) * 1000):03d}"
        name = adv.local_name or device.name or "<unnamed>"
        mfg = format_mfg(adv.manufacturer_data)
        delta_str = f"{delta:7.3f}s" if delta is not None else "    --- "

        writer.writerow(
            [
                packet_count,
                now_wall,
                f"{elapsed:.3f}",
                f"{delta:.3f}" if delta is not None else "",
                adv.rssi,
                device.address,
                name,
                mfg,
            ]
        )
        csv_file.flush()

        print(
            f"[{now_wall}] #{packet_count:<4d} | dt={delta_str} | rssi={adv.rssi:>4d} dBm | "
            f"{name} | mfg={mfg}",
            flush=True,
        )

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        next_summary = start_mono + 60.0
        end_mono = start_mono + args.duration
        while True:
            now = time.monotonic()
            if now >= end_mono:
                break
            sleep_for = min(1.0, end_mono - now)
            await asyncio.sleep(sleep_for)
            if time.monotonic() >= next_summary and time.monotonic() < end_mono - 5.0:
                print_stats(deltas, packet_count, time.monotonic() - start_mono, "Progress Summary")
                next_summary += 60.0
    finally:
        await scanner.stop()
        csv_file.close()

    print_stats(deltas, packet_count, time.monotonic() - start_mono, "Final Summary")
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Continuously measure BLE advertisement intervals for HK13_XXXX."
    )
    parser.add_argument(
        "--name", default=DEFAULT_NAME, help=f"Target BLE name (default: {DEFAULT_NAME})"
    )
    parser.add_argument(
        "--mac", default=DEFAULT_MAC, help=f"Target BLE MAC (default: {DEFAULT_MAC})"
    )
    parser.add_argument(
        "--duration",
        type=float,
        default=DEFAULT_DURATION,
        help=f"Total continuous scan duration in seconds (default: {int(DEFAULT_DURATION)} = 10 min)",
    )
    parser.add_argument(
        "--output",
        default="data/adv_log_HK13_XXXX.csv",
        help="CSV log output path (default: data/adv_log_HK13_XXXX.csv)",
    )
    args = parser.parse_args()

    try:
        sys.exit(asyncio.run(run(args)))
    except KeyboardInterrupt:
        print("\nStopped by user.")
        sys.exit(0)
    except Exception as exc:
        print(f"BLE scan error: {exc}", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()

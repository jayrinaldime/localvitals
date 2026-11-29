#!/usr/bin/env python3
"""Sync watch clock & timezone (cmd 0x01) and decode primary (0x01) + extended (0x3C) capabilities."""

from __future__ import annotations

import argparse
import datetime
from _ble_common import (
    DIS_FW_REV_UUID,
    DIS_HW_REV_UUID,
    add_ble_args,
    connect_watch,
    run_main,
    send_16b_single,
    to_bcd,
)

CMD_SET_TIME = 0x01
CMD_CAPS_EXT = 0x3C


def build_time_payload(lang_id: int = 1) -> tuple[bytes, datetime.datetime, float]:
    now = datetime.datetime.now().astimezone()
    tz_hours = (now.utcoffset().total_seconds() if now.utcoffset() else 0.0) / 3600.0
    tz_byte = int((((tz_hours + 24.0) % 24.0) * 2.0) + 1.0) & 0xFF
    payload = bytes(
        [
            to_bcd(now.year % 2000),
            to_bcd(now.month),
            to_bcd(now.day),
            to_bcd(now.hour),
            to_bcd(now.minute),
            to_bcd(now.second),
            lang_id & 0xFF,
            tz_byte,
        ]
    )
    return payload, now, tz_hours


def decode_primary_caps(b: bytes) -> dict[str, object]:
    return {
        "temperature_card": b[0] == 1,
        "watchface_plate": bool(b[1] & 0x01),
        "heart_rate": (b[1] & 0x40) == 0,
        "sleep": (b[1] & 0x80) == 0,
        "female_health": bool(b[2] & 0x01),
        "spo2": bool(b[3] & 0x02),
        "blood_pressure": bool(b[3] & 0x04),
        "one_key_measure": bool(b[3] & 0x10),
        "screen_width": int.from_bytes(b[4:6], "little"),
        "screen_height": int.from_bytes(b[6:8], "little"),
        "new_sleep_0x27": b[8] == 1,
        "built_in_gps": bool(b[10] & 0x08),
        "app_measure_0x69": bool(b[10] & 0x20),
        "blood_sugar": bool(b[11] & 0x80),
        "stress": bool(b[13] & 0x10),
        "hrv": bool(b[13] & 0x20),
    }


def decode_ext_caps(b: bytes) -> dict[str, object]:
    return {
        "screenless": bool(b[1] & 0x40),
        "sedentary_reminder": bool(b[3] & 0x04),
        "drink_reminder": bool(b[3] & 0x08),
        "notifications": bool(b[3] & 0x20),
        "alarm": bool(b[6] & 0x40),
        "dnd": bool(b[6] & 0x80),
        "call_reminder": bool(b[7] & 0x02),
        "ecg": bool(b[9] & 0x02),
        "audio": bool(b[9] & 0x10),
        "meeting_record": bool(b[9] & 0x20),
        "watch_body_battery": bool(b[9] & 0x40),
        "app_start_sport": bool(b[11] & 0x01),
    }


async def run(args: argparse.Namespace) -> int:
    payload, now, tz_hours = build_time_payload(args.lang)
    async with connect_watch(args) as client:
        for label, uuid in (("Firmware", DIS_FW_REV_UUID), ("Hardware", DIS_HW_REV_UUID)):
            try:
                val = await client.read_gatt_char(uuid)
                print(f"  {label:<10}: {val.decode('utf-8', errors='replace').strip()}")
            except Exception:
                pass

        print(
            f"\nSyncing clock (0x01) -> {now.strftime('%Y-%m-%d %H:%M:%S')} (UTC{tz_hours:+.1f}h)..."
        )
        resp_01 = await send_16b_single(
            client, CMD_SET_TIME, payload, timeout=args.timeout, raw=args.raw
        )
        print(f"  0x01 reply : {resp_01.hex(' ')}")
        print("\nPrimary Capabilities (0x01):")
        for k, v in decode_primary_caps(resp_01[1:15]).items():
            print(f"  {k:<20}: {v}")

        resp_3c = await send_16b_single(
            client, CMD_CAPS_EXT, b"", timeout=args.timeout, raw=args.raw
        )
        print(f"\n  0x3C reply : {resp_3c.hex(' ')}")
        print("\nExtended Capabilities (0x3C):")
        for k, v in decode_ext_caps(resp_3c[1:15]).items():
            print(f"  {k:<20}: {v}")
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Sync time (0x01) and query watch capabilities (0x01 & 0x3C)."
    )
    add_ble_args(parser)
    parser.add_argument(
        "--lang", type=int, default=1, help="Watch language ID (default: 1 = English)"
    )
    run_main(run, parser)


if __name__ == "__main__":
    main()

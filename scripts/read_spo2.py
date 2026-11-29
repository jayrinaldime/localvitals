#!/usr/bin/env python3
"""Read Hourly SpO2 min/max (BigData 0x2A) and Manual SpO2 history (BigData 0x49)."""

from __future__ import annotations

import argparse
import datetime
from _ble_common import add_ble_args, connect_watch, run_main, send_bigdata

BD_HOURLY_SPO2 = 0x2A
BD_MANUAL_SPO2 = 0x49


async def read_hourly_spo2(client, day_flag: int, timeout: float, raw: bool) -> None:
    payload = await send_bigdata(
        client, BD_HOURLY_SPO2, bytes([day_flag]), timeout=timeout, raw=raw
    )
    print(f"\n=== Hourly Blood Oxygen / SpO2 (BigData 0x2A, dayFlag=0x{day_flag:02X}) ===")
    num_days = len(payload) // 49
    if num_days == 0:
        print(f"  No hourly SpO2 day blocks returned (payload={len(payload)} bytes).")
        return

    today = datetime.datetime.now().astimezone().date()
    for d in range(num_days):
        rec = payload[d * 49 : (d + 1) * 49]
        day_offset = rec[0]
        target_date = today - datetime.timedelta(days=day_offset)
        # Per e8/B.java:283-295: odd index (1,3..47) = max, even index (2,4..48) = min
        hours = []
        for h in range(24):
            max_v = rec[1 + h * 2]
            min_v = rec[2 + h * 2]
            if max_v > 0 or min_v > 0:
                hours.append((h, min_v, max_v))
        print(f"  dayOffset={day_offset} ({target_date}) — {len(hours)} hour(s) with data:")
        for h, min_v, max_v in hours:
            print(f"    {target_date} {h:02d}:00 | min={min_v}% | max={max_v}%")


async def read_manual_spo2(client, day_flag: int, timeout: float, raw: bool) -> None:
    print(f"\n=== Manual Blood Oxygen / SpO2 (BigData 0x49, dayFlag=0x{day_flag:02X}) ===")
    try:
        payload = await send_bigdata(
            client, BD_MANUAL_SPO2, bytes([day_flag]), timeout=timeout, raw=raw
        )
    except Exception as exc:
        print(f"  No response / error: {exc}")
        return
    if len(payload) < 1:
        print("  Empty payload.")
        return
    # Per O6/i.java:53-68: payload[0]=dayOffset, then 3-byte records (minute_u16_le, value_u8)
    day_offset = payload[0]
    today = datetime.datetime.now().astimezone().date()
    target_date = today - datetime.timedelta(days=day_offset)
    body = payload[1:]
    count = len(body) // 3
    print(f"  dayOffset={day_offset} ({target_date}) — {count} manual reading(s):")
    for i in range(count):
        minute = int.from_bytes(body[i * 3 : i * 3 + 2], "little")
        val = body[i * 3 + 2]
        hh, mm = divmod(minute, 60)
        print(f"    {target_date} {hh:02d}:{mm:02d} : {val}%")


async def run(args: argparse.Namespace) -> int:
    day_flag = 0xFF if args.all else (args.day & 0xFF)
    async with connect_watch(args) as client:
        await read_hourly_spo2(client, day_flag, args.timeout, args.raw)
        if args.manual:
            await read_manual_spo2(client, day_flag, args.timeout, args.raw)
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read Hourly (0x2A) and Manual (0x49) SpO2 from HK13_XXXX."
    )
    add_ble_args(parser)
    parser.add_argument("--day", type=int, default=0, help="Day offset (0=today, 1=yesterday)")
    parser.add_argument("--all", action="store_true", help="Fetch all buffered days (dayFlag=0xFF)")
    parser.add_argument(
        "--manual", action="store_true", help="Also query manual SpO2 history (0x49)"
    )
    run_main(run, parser)


if __name__ == "__main__":
    main()

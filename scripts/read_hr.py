#!/usr/bin/env python3
"""Read 5-minute Heart Rate history (0x15) and optional Manual HR history (BigData 0x28)."""

from __future__ import annotations

import argparse
import datetime
from _ble_common import (
    add_ble_args,
    connect_watch,
    run_main,
    send_16b_multi,
    send_bigdata,
)

CMD_HR_HISTORY = 0x15
BD_MANUAL_HR = 0x28


async def read_5m_hr(client, day_offset: int, timeout: float, raw: bool) -> None:
    now_local = datetime.datetime.now().astimezone()
    tz_offset_sec = int(now_local.utcoffset().total_seconds()) if now_local.utcoffset() else 0
    target_date = now_local.date() - datetime.timedelta(days=day_offset)
    midnight_local = datetime.datetime.combine(
        target_date, datetime.time.min, tzinfo=now_local.tzinfo
    )
    # Per e8/S0.java:285 & X6/H.java:42-43, watch expects local_midnight_unix + tz_offset_sec (u32 LE)
    query_ts = int(midnight_local.timestamp()) + tz_offset_sec
    payload = query_ts.to_bytes(4, "little")

    total_packets = 0
    interval_min = 5
    samples: list[int] = []
    watch_ts: int | None = None

    def on_packet(b: bytes) -> bool:
        nonlocal total_packets, interval_min, watch_ts
        idx = b[0]
        if idx == 0xFF:
            return False
        if idx == 0x00:
            total_packets = b[1]
            interval_min = b[2] or 5
            return True
        if idx == 0x01:
            watch_ts = int.from_bytes(b[1:5], "little") - tz_offset_sec
            samples.extend(b[5:14])
            return True
        samples.extend(b[1:14])
        if total_packets > 0 and idx == total_packets - 1:
            return False
        if day_offset == 0 and idx == 23:
            return False
        return True

    await send_16b_multi(client, CMD_HR_HISTORY, payload, on_packet, timeout=timeout, raw=raw)

    samples = samples[:288]
    valid = [(i, bpm) for i, bpm in enumerate(samples) if bpm > 0]
    print(f"\n=== Heart Rate History (0x15, dayOffset={day_offset}, date={target_date}) ===")
    print(f"  Interval       : {interval_min} min")
    print(f"  Raw slots      : {len(samples)} | Non-zero readings: {len(valid)}")
    if not valid:
        print("  No heart rate readings found for this day.")
        return

    bpms = [bpm for _, bpm in valid]
    print(f"  Min / Avg / Max: {min(bpms)} / {sum(bpms) / len(bpms):.1f} / {max(bpms)} bpm")
    for slot, bpm in valid:
        hh, mm = divmod(slot * interval_min, 60)
        print(f"    {target_date} {hh:02d}:{mm:02d} (slot {slot:03d}) : {bpm} bpm")


async def read_manual_hr(client, all_days: bool, timeout: float, raw: bool) -> None:
    req = bytes([0xFF if all_days else 0x00])
    print(f"\n=== Manual Heart Rate History (BigData 0x28, all={all_days}) ===")
    try:
        data = await send_bigdata(client, BD_MANUAL_HR, req, timeout=timeout, raw=raw)
    except Exception as exc:
        print(f"  Failed or no response: {exc}")
        return
    print(f"  Payload length : {len(data)} bytes")
    if data:
        print(f"  Hex            : {data.hex(' ')}")
    else:
        print("  Empty payload (no manual HR records).")


async def run(args: argparse.Namespace) -> int:
    async with connect_watch(args) as client:
        await read_5m_hr(client, args.day, args.timeout, args.raw)
        if args.manual:
            await read_manual_hr(client, args.day != 0, args.timeout, args.raw)
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read 5-min Heart Rate history (0x15) from HK13_XXXX."
    )
    add_ble_args(parser)
    parser.add_argument(
        "--day", type=int, default=0, help="Day offset (0=today, 1=yesterday, ..., 6)"
    )
    parser.add_argument(
        "--manual", action="store_true", help="Also query BigData 0x28 manual HR history"
    )
    run_main(run, parser)


if __name__ == "__main__":
    main()

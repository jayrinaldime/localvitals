#!/usr/bin/env python3
"""Read 30-minute Stress (0x37) and HRV (0x39) history from HK13_XXXX."""

from __future__ import annotations

import argparse
import datetime
from _ble_common import add_ble_args, connect_watch, run_main, send_16b_multi

CMD_STRESS_HISTORY = 0x37
CMD_HRV_HISTORY = 0x39


async def read_30m_series(
    client,
    cmd_id: int,
    label: str,
    unit: str,
    day_offset: int,
    timeout: float,
    raw: bool,
) -> None:
    total_packets = 0
    interval_min = 30
    resp_day_offset = day_offset
    values: list[int] = []

    def on_packet(b: bytes) -> bool:
        nonlocal total_packets, interval_min, resp_day_offset
        idx = b[0]
        if idx == 0xFF:
            return False
        if idx == 0x00:
            total_packets = b[1]
            interval_min = b[2] or 30
            return True
        if idx == 0x01:
            resp_day_offset = b[1]
            values.extend(b[2:14])
            return True
        values.extend(b[1:14])
        if total_packets > 0 and idx == total_packets - 1:
            return False
        return True

    await send_16b_multi(
        client, cmd_id, bytes([day_offset & 0xFF]), on_packet, timeout=timeout, raw=raw
    )

    max_slots = max(1, 1440 // interval_min)
    values = values[:max_slots]
    today = datetime.datetime.now().astimezone().date()
    target_date = today - datetime.timedelta(days=resp_day_offset)
    valid = [(i, v) for i, v in enumerate(values) if v > 0]

    print(
        f"\n=== {label} History (0x{cmd_id:02X}, dayOffset={resp_day_offset}, date={target_date}) ==="
    )
    print(
        f"  Interval       : {interval_min} min | Non-zero readings: {len(valid)} / {len(values)}"
    )
    if not valid:
        print(f"  No {label.lower()} readings found for this day.")
        return

    nums = [v for _, v in valid]
    print(f"  Min / Avg / Max: {min(nums)} / {sum(nums) / len(nums):.1f} / {max(nums)} {unit}")
    for slot, val in valid:
        hh, mm = divmod(slot * interval_min, 60)
        print(f"    {target_date} {hh:02d}:{mm:02d} (slot {slot:02d}) : {val} {unit}")


async def run(args: argparse.Namespace) -> int:
    async with connect_watch(args) as client:
        if not args.hrv_only:
            await read_30m_series(
                client, CMD_STRESS_HISTORY, "Stress", "pts", args.day, args.timeout, args.raw
            )
        if not args.stress_only:
            await read_30m_series(
                client, CMD_HRV_HISTORY, "HRV", "ms", args.day, args.timeout, args.raw
            )
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read 30-min Stress (0x37) and HRV (0x39) history."
    )
    add_ble_args(parser)
    parser.add_argument(
        "--day", type=int, default=0, help="Day offset (0=today, 1=yesterday, ..., 6)"
    )
    parser.add_argument("--stress-only", action="store_true", help="Only read Stress (0x37)")
    parser.add_argument("--hrv-only", action="store_true", help="Only read HRV (0x39)")
    run_main(run, parser)


if __name__ == "__main__":
    main()

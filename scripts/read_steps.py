#!/usr/bin/env python3
"""Read today's step totals (0x48) and 15-minute step/calorie/distance history (0x43)."""

from __future__ import annotations

import argparse
from _ble_common import (
    add_ble_args,
    connect_watch,
    from_bcd,
    run_main,
    send_16b_multi,
    send_16b_single,
)

CMD_TODAY_TOTALS = 0x48
CMD_STEP_DETAILS = 0x43


async def read_today_totals(client, timeout: float, raw: bool) -> None:
    resp = await send_16b_single(client, CMD_TODAY_TOTALS, b"", timeout=timeout, raw=raw)
    b = resp[1:15]
    total_steps = int.from_bytes(b[0:3], "big")
    running_steps = int.from_bytes(b[3:6], "big")
    calories = int.from_bytes(b[6:9], "big")
    distance_m = int.from_bytes(b[9:12], "big")
    active_sec = int.from_bytes(b[12:14], "big") * 60
    print("\n=== Today's Total Summary (0x48) ===")
    print(f"  Total Steps   : {total_steps}")
    print(f"  Running Steps : {running_steps}")
    print(f"  Calories      : {calories}")
    print(f"  Distance      : {distance_m} m")
    print(f"  Active Time   : {active_sec // 60} min ({active_sec} s)")


async def read_15m_details(client, day_offset: int, timeout: float, raw: bool) -> None:
    pkt_count = 0
    cal_x10 = False
    rows: list[tuple[str, int, int, int, int]] = []

    def on_packet(b: bytes) -> bool:
        nonlocal pkt_count, cal_x10
        if pkt_count == 0 and b[0] == 0xFF:
            return False
        if pkt_count == 0 and b[0] == 0xF0:
            cal_x10 = b[2] == 1
            pkt_count += 1
            return True

        year = from_bcd(b[0]) + 2000
        month = from_bcd(b[1])
        day = from_bcd(b[2])
        slot = b[3]
        pkt_idx = b[4]
        total_pkts = b[5]
        calories = int.from_bytes(b[6:8], "little") * (10 if cal_x10 else 1)
        steps = int.from_bytes(b[8:10], "little")
        distance_m = int.from_bytes(b[10:12], "little")
        rows.append((f"{year:04d}-{month:02d}-{day:02d}", slot, steps, calories, distance_m))
        pkt_count += 1
        return pkt_idx != total_pkts - 1

    payload = bytes([day_offset & 0xFF, 0x0F, 0x00, 0x5F, 0x01])
    await send_16b_multi(client, CMD_STEP_DETAILS, payload, on_packet, timeout=timeout, raw=raw)

    print(f"\n=== 15-Minute Activity Details (0x43, dayOffset={day_offset}) ===")
    if not rows:
        print("  No 15-minute step records returned for this day.")
        return
    total_s = sum(r[2] for r in rows)
    total_c = sum(r[3] for r in rows)
    total_d = sum(r[4] for r in rows)
    print(
        f"  Slots returned: {len(rows)} | Sum Steps={total_s} | Sum Cal={total_c} | Sum Dist={total_d} m"
    )
    for date_s, slot, steps, cal, dist in sorted(rows, key=lambda r: r[1]):
        hh, mm = divmod(slot * 15, 60)
        print(
            f"    {date_s} {hh:02d}:{mm:02d} (slot {slot:02d}) | steps={steps:<5d} | cal={cal:<6d} | dist={dist} m"
        )


async def run(args: argparse.Namespace) -> int:
    async with connect_watch(args) as client:
        if not args.details_only:
            await read_today_totals(client, args.timeout, args.raw)
        if not args.totals_only:
            await read_15m_details(client, args.day, args.timeout, args.raw)
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read today's totals (0x48) and 15-min step history (0x43)."
    )
    add_ble_args(parser)
    parser.add_argument(
        "--day",
        type=int,
        default=0,
        help="Day offset for 0x43 details (0=today, 1=yesterday, max 29)",
    )
    parser.add_argument(
        "--totals-only", action="store_true", help="Only query today's totals (0x48)"
    )
    parser.add_argument(
        "--details-only", action="store_true", help="Only query 15-min details (0x43)"
    )
    run_main(run, parser)


if __name__ == "__main__":
    main()

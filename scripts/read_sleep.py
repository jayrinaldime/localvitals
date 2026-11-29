#!/usr/bin/env python3
"""Read Sleep (BigData 0x27) and Nap (BigData 0x3E) records from HK13_XXXX."""

from __future__ import annotations

import argparse
import datetime
from _ble_common import add_ble_args, connect_watch, run_main, send_bigdata

BD_SLEEP = 0x27
BD_NAP = 0x3E

STAGE_NAMES = {
    0: "awake/gap",
    1: "deep",
    2: "light",
    3: "rem",
    4: "awake",
    5: "nap",
}


def parse_sleep_blocks(payload: bytes, is_nap: bool) -> list[dict[str, object]]:
    """Parse BigData 0x27 / 0x3E payload (see O6/k.java:456, 470 and O6/n.java:128-250).

    payload[0] = day_count (header byte); day blocks start at offset 1:
      block[0]     = day_offset
      block[1]     = data_len (block total length = data_len + 2)
      block[2..3]  = start_min (u16 LE, minutes from midnight)
      block[4..5]  = end_min (u16 LE, minutes from midnight)
      block[6..]   = repeating (stage, duration_min) pairs
    """
    sessions: list[dict[str, object]] = []
    if len(payload) < 2:
        return sessions

    today = datetime.datetime.now().astimezone().date()
    pos = 1  # payload[0] is count/header (offset 6 in full 0xBC frame, blocks begin at frame[7])
    while pos + 2 <= len(payload):
        day_offset = payload[pos]
        data_len = payload[pos + 1]
        block_len = data_len + 2
        if pos + block_len > len(payload) or block_len < 6:
            break
        block = payload[pos : pos + block_len]
        pos += block_len

        start_min = int.from_bytes(block[2:4], "little")
        end_min = int.from_bytes(block[4:6], "little")
        segments: list[tuple[int, str, int]] = []
        raw_segs = block[6:]
        for i in range(0, len(raw_segs) - 1, 2):
            stage = raw_segs[i]
            dur = raw_segs[i + 1]
            segments.append((stage, STAGE_NAMES.get(stage, f"stage_{stage}"), dur))

        total_min = sum(dur for _, _, dur in segments)
        wake_date = today - datetime.timedelta(days=day_offset)
        end_dt = datetime.datetime.combine(wake_date, datetime.time.min) + datetime.timedelta(
            minutes=end_min
        )
        start_dt = end_dt - datetime.timedelta(minutes=total_min)

        sessions.append(
            {
                "day_offset": day_offset,
                "date": str(wake_date),
                "is_nap": is_nap,
                "start": start_dt.strftime("%Y-%m-%d %H:%M"),
                "end": end_dt.strftime("%Y-%m-%d %H:%M"),
                "raw_start_min": start_min,
                "raw_end_min": end_min,
                "total_min": total_min,
                "segments": segments,
            }
        )
    return sessions


def print_sessions(title: str, sessions: list[dict[str, object]]) -> None:
    print(f"\n=== {title} ===")
    if not sessions:
        print("  No sessions returned.")
        return
    for s in sessions:
        segs = s["segments"]
        by_stage: dict[str, int] = {}
        for _, name, dur in segs:
            by_stage[name] = by_stage.get(name, 0) + dur
        stage_summary = ", ".join(f"{k}={v}m" for k, v in by_stage.items())
        print(
            f"  dayOffset={s['day_offset']} ({s['date']}) | {s['start']} -> {s['end']} "
            f"| total={s['total_min']}m | {stage_summary}"
        )
        seg_str = " -> ".join(f"{name}({code}):{dur}m" for code, name, dur in segs)
        print(f"    segments: {seg_str}")


async def run(args: argparse.Namespace) -> int:
    day_flag = 0xFF if args.all else (args.day & 0xFF)
    async with connect_watch(args) as client:
        payload = await send_bigdata(
            client, BD_SLEEP, bytes([day_flag, 0x01]), timeout=args.timeout, raw=args.raw
        )
        if args.raw:
            print(f"  [0x27 payload] ({len(payload)}B) {payload.hex(' ')}")
        print_sessions(
            f"Main Sleep (BigData 0x27, dayFlag=0x{day_flag:02X})",
            parse_sleep_blocks(payload, is_nap=False),
        )

        if args.naps:
            try:
                nap_payload = await send_bigdata(
                    client, BD_NAP, bytes([day_flag, 0x01]), timeout=args.timeout, raw=args.raw
                )
                if args.raw:
                    print(f"  [0x3E payload] ({len(nap_payload)}B) {nap_payload.hex(' ')}")
                print_sessions(
                    f"Naps (BigData 0x3E, dayFlag=0x{day_flag:02X})",
                    parse_sleep_blocks(nap_payload, is_nap=True),
                )
            except Exception as exc:
                print(f"\n=== Naps (BigData 0x3E) ===\n  No nap data / error: {exc}")
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read Sleep (BigData 0x27) and Naps (0x3E) from HK13_XXXX."
    )
    add_ble_args(parser)
    parser.add_argument("--day", type=int, default=0, help="Day offset (0=today, 1=yesterday)")
    parser.add_argument(
        "--all", action="store_true", help="Fetch all buffered sleep days (dayFlag=0xFF)"
    )
    parser.add_argument("--naps", action="store_true", help="Also query Nap data (BigData 0x3E)")
    run_main(run, parser)


if __name__ == "__main__":
    main()

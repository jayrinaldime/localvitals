#!/usr/bin/env python3
"""Run a real-time on-demand measurement (0x69 start / 0x6A stop) for HR, SpO2, Stress, or HRV."""

from __future__ import annotations

import argparse
import asyncio
import time
from _ble_common import (
    UART_NOTIFY_UUID,
    UART_WRITE_UUID,
    add_ble_args,
    build_16b_cmd,
    connect_watch,
    run_main,
    verify_16b_packet,
)

CMD_LIVE_START = 0x69
CMD_LIVE_STOP = 0x6A

METRIC_MAP = {
    "hr": (1, 0x00, "Heart Rate", "bpm"),
    "spo2": (3, 0x25, "Blood Oxygen (SpO2)", "%"),
    "stress": (8, 0x25, "Stress", "pts"),
    "hrv": (10, 0x25, "HRV", "ms"),
}


async def run(args: argparse.Namespace) -> int:
    m_type, m_param, label, unit = METRIC_MAP[args.metric]
    readings: list[int] = []
    stop_event = asyncio.Event()

    async with connect_watch(args) as client:

        def on_notify(_sender: int, data_ba: bytearray) -> None:
            data = bytes(data_ba)
            if args.raw:
                print(f"  [RX 16B] {data.hex(' ')}", flush=True)
            if not verify_16b_packet(data):
                return
            cmd_id = data[0] & 0x7F
            if cmd_id not in (CMD_LIVE_START, CMD_LIVE_STOP):
                return
            b = data[1:15]
            rx_type = b[0]
            err_code = b[1]
            val = b[2]
            ts = time.strftime("%H:%M:%S")
            if cmd_id == CMD_LIVE_START and rx_type == m_type:
                if err_code != 0:
                    print(f"[{ts}] Watch reported status/error={err_code} (val={val})", flush=True)
                elif val > 0:
                    readings.append(val)
                    print(f"[{ts}] {label}: {val} {unit}", flush=True)
                else:
                    print(f"[{ts}] Measuring {label}... (waiting for sensor lock)", flush=True)
            elif cmd_id == CMD_LIVE_STOP and rx_type == m_type:
                print(
                    f"[{ts}] Stopped {label} (final val={val} {unit}, status={err_code})",
                    flush=True,
                )
                stop_event.set()

        await client.start_notify(UART_NOTIFY_UUID, on_notify)
        start_pkt = build_16b_cmd(CMD_LIVE_START, bytes([m_type, m_param]))
        stop_pkt = build_16b_cmd(CMD_LIVE_STOP, bytes([m_type, 0x00, 0x00]))
        try:
            print(
                f"Starting live {label} measurement for {args.duration:.0f}s (Ctrl+C to stop early)..."
            )
            if args.raw:
                print(f"  [TX 16B] {start_pkt.hex(' ')}")
            await client.write_gatt_char(UART_WRITE_UUID, start_pkt, response=True)
            try:
                await asyncio.sleep(args.duration)
            except asyncio.CancelledError:
                pass
        finally:
            print(f"\nSending stop command (0x6A, type={m_type})...")
            try:
                if args.raw:
                    print(f"  [TX 16B] {stop_pkt.hex(' ')}")
                await client.write_gatt_char(UART_WRITE_UUID, stop_pkt, response=True)
                try:
                    await asyncio.wait_for(stop_event.wait(), timeout=2.0)
                except asyncio.TimeoutError:
                    pass
            finally:
                await client.stop_notify(UART_NOTIFY_UUID)

    if readings:
        print(
            f"\nSummary ({len(readings)} readings): "
            f"last={readings[-1]} {unit}, min={min(readings)}, avg={sum(readings)/len(readings):.1f}, max={max(readings)}"
        )
    else:
        print("\nNo non-zero live readings received (ensure watch is worn snugly on wrist).")
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Run live real-time measurement (0x69 / 0x6A) on HK13_XXXX."
    )
    parser.add_argument("metric", choices=list(METRIC_MAP.keys()), help="Metric to measure live")
    parser.add_argument(
        "--duration", type=float, default=30.0, help="Measurement duration in seconds (default: 30)"
    )
    add_ble_args(parser)
    run_main(run, parser)


if __name__ == "__main__":
    main()

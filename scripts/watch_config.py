#!/usr/bin/env python3
"""Read or write HK13_XXXX sensor monitoring configs (0x16 HR, 0x2C SpO2, 0x36 Stress, 0x38 HRV)."""

from __future__ import annotations

import argparse
from _ble_common import add_ble_args, connect_watch, run_main, send_16b_single

CMD_HR_CFG = 0x16
CMD_SPO2_CFG = 0x2C
CMD_STRESS_CFG = 0x36
CMD_HRV_CFG = 0x38


def parse_bool_str(val: str) -> bool:
    v = val.strip().lower()
    if v in ("1", "on", "true", "yes", "enable"):
        return True
    if v in ("0", "off", "false", "no", "disable"):
        return False
    raise argparse.ArgumentTypeError(f"Expected on/off, got {val!r}")


async def read_all_configs(client, timeout: float, raw: bool) -> dict[str, bytes]:
    print("\nReading current sensor configurations...")
    results: dict[str, bytes] = {}

    r_hr = await send_16b_single(client, CMD_HR_CFG, bytes([0x01]), timeout=timeout, raw=raw)
    b = r_hr[1:15]
    results["hr"] = b
    print(
        f"  HR (0x16)     : enabled={b[1] == 1} (raw={b[1]}), interval={b[2]} min, "
        f"min_interval={b[3]} min, low_warn={b[4]} bpm, high_warn={b[5]} bpm, warn_switch={b[6]}"
    )

    r_spo2 = await send_16b_single(client, CMD_SPO2_CFG, bytes([0x01]), timeout=timeout, raw=raw)
    b = r_spo2[1:15]
    results["spo2"] = b
    print(f"  SpO2 (0x2C)   : enabled={b[1] == 1} (raw={b[1]})")

    r_stress = await send_16b_single(
        client, CMD_STRESS_CFG, bytes([0x01]), timeout=timeout, raw=raw
    )
    b = r_stress[1:15]
    results["stress"] = b
    print(f"  Stress (0x36) : enabled={b[1] == 1} (raw={b[1]})")

    r_hrv = await send_16b_single(client, CMD_HRV_CFG, bytes([0x01]), timeout=timeout, raw=raw)
    b = r_hrv[1:15]
    results["hrv"] = b
    print(
        f"  HRV (0x38)    : enabled={b[1] == 1} (raw={b[1]}), flag={b[2]}, interval={b[3] or 30} min"
    )
    return results


async def run(args: argparse.Namespace) -> int:
    async with connect_watch(args) as client:
        current = await read_all_configs(client, args.timeout, args.raw)
        wrote_any = False

        if any(
            x is not None
            for x in (args.hr, args.hr_interval, args.hr_low, args.hr_high, args.hr_warn)
        ):
            cur = current["hr"]
            enabled = args.hr if args.hr is not None else (cur[1] == 1)
            interval = args.hr_interval if args.hr_interval is not None else (cur[2] or 10)
            min_int = cur[3] or 5
            low_thr = args.hr_low if args.hr_low is not None else cur[4]
            high_thr = args.hr_high if args.hr_high is not None else cur[5]
            if args.hr_warn is not None:
                warn_sw = 1 if args.hr_warn else 2
            else:
                warn_sw = cur[6]
            # Per docs/feature_analysis_via_sourcecode.md: enable=0x01 ON, 0x02 OFF
            payload = bytes(
                [0x02, 0x01 if enabled else 0x02, interval, min_int, low_thr, high_thr, warn_sw]
            )
            print(f"\nWriting HR config (0x16): {payload.hex(' ')}")
            await send_16b_single(client, CMD_HR_CFG, payload, timeout=args.timeout, raw=args.raw)
            wrote_any = True

        if args.spo2 is not None:
            payload = bytes([0x02, 0x01 if args.spo2 else 0x00])
            print(f"\nWriting SpO2 config (0x2C): {payload.hex(' ')}")
            await send_16b_single(client, CMD_SPO2_CFG, payload, timeout=args.timeout, raw=args.raw)
            wrote_any = True

        if args.stress is not None:
            payload = bytes([0x02, 0x01 if args.stress else 0x00])
            print(f"\nWriting Stress config (0x36): {payload.hex(' ')}")
            await send_16b_single(
                client, CMD_STRESS_CFG, payload, timeout=args.timeout, raw=args.raw
            )
            wrote_any = True

        if args.hrv is not None:
            payload = bytes([0x02, 0x01 if args.hrv else 0x00])
            print(f"\nWriting HRV config (0x38): {payload.hex(' ')}")
            await send_16b_single(client, CMD_HRV_CFG, payload, timeout=args.timeout, raw=args.raw)
            wrote_any = True

        if wrote_any:
            print("\nRe-reading to verify applied settings:")
            await read_all_configs(client, args.timeout, args.raw)

    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Read (default) or update HK13_XXXX continuous sensor configs."
    )
    add_ble_args(parser)
    parser.add_argument(
        "--hr", type=parse_bool_str, default=None, help="Enable/disable continuous HR (on/off)"
    )
    parser.add_argument(
        "--hr-interval",
        type=int,
        choices=[5, 10, 15, 20, 30, 60],
        default=None,
        help="Continuous HR interval in minutes",
    )
    parser.add_argument(
        "--hr-low", type=int, default=None, help="Low HR warning threshold BPM (0 = disabled)"
    )
    parser.add_argument(
        "--hr-high", type=int, default=None, help="High HR warning threshold BPM (0 = disabled)"
    )
    parser.add_argument(
        "--hr-warn", type=parse_bool_str, default=None, help="HR warning main switch (on/off)"
    )
    parser.add_argument(
        "--spo2", type=parse_bool_str, default=None, help="Enable/disable timed SpO2 (on/off)"
    )
    parser.add_argument(
        "--stress",
        type=parse_bool_str,
        default=None,
        help="Enable/disable continuous Stress (on/off)",
    )
    parser.add_argument(
        "--hrv", type=parse_bool_str, default=None, help="Enable/disable continuous HRV (on/off)"
    )
    run_main(run, parser)


if __name__ == "__main__":
    main()

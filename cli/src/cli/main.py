"""watchctl CLI: local-first BLE companion for HK13_XXXX backed by SQLAlchemy + Pydantic + Pandas."""

from __future__ import annotations

import argparse
import asyncio
import datetime
import json
import sys
import time
from pathlib import Path

from core.analytics.alerts import evaluate_low_battery, evaluate_push_alert
from core.analytics.energy_score import (
    build_daily_summary,
    compute_energy_score_for_date,
)
from core.ble.transport import WatchBLEClient
from core.config import (
    DEFAULT_DB_PATH,
    DEFAULT_DEVICE_MAC,
    DEFAULT_DEVICE_NAME,
    DEFAULT_LOOKBACK_DAYS,
    DEFAULT_SCAN_TIMEOUT,
)
from core.db.models import EXPORTABLE_TABLES
from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from core.protocol.constants import (
    CMD_BATTERY,
    CMD_FIND_DEVICE,
    CMD_HR_CONFIG,
    CMD_HRV_CONFIG,
    CMD_LIVE_START,
    CMD_LIVE_STOP,
    CMD_SPO2_CONFIG,
    CMD_STRESS_CONFIG,
    FIND_DEVICE_PAYLOAD,
    LIVE_METRICS,
)
from core.protocol.live import (
    build_live_start_payload,
    build_live_stop_payload,
    parse_live_packet,
)
from core.protocol.push import parse_push_packet
from core.protocol.settings import (
    VALID_HR_INTERVALS,
    build_hr_config_write,
    build_hrv_config_write,
    build_spo2_config_write,
    build_stress_config_write,
    parse_hr_config,
    parse_hrv_config,
    parse_spo2_config,
    parse_stress_config,
)
from core.protocol.system import parse_battery_response
from core.schemas import DeviceInfoDTO, HRConfigDTO, PointMeasurementDTO
from core.sync.engine import ALL_SYNC_DOMAINS, SyncEngine
from core.sync.timestamps import current_local_context


def _parse_bool(val: str) -> bool:
    v = val.strip().lower()
    if v in ("1", "on", "true", "yes", "enable"):
        return True
    if v in ("0", "off", "false", "no", "disable"):
        return False
    raise argparse.ArgumentTypeError(f"Expected on/off, got {val!r}")


def _make_repo(args: argparse.Namespace) -> WatchRepository:
    return WatchRepository.from_config(db_path=args.db, db_url=args.db_url)


def _make_ble_client(args: argparse.Namespace, repo: WatchRepository) -> WatchBLEClient:
    os_addr = args.address
    cached_addr: str | None = None
    if os_addr is None and not getattr(args, "no_cache", False):
        dev = repo.get_device(args.mac)
        if dev and dev.os_ble_address:
            cached_addr = dev.os_ble_address

    def on_push(pkt: bytes) -> None:
        ev = parse_push_packet(pkt)
        alert = evaluate_push_alert(args.mac, ev)
        if alert is not None:
            repo.upsert_alert(alert)
            print(f"[PUSH ALERT] {alert.message}", flush=True)

    raw_logger = (
        (lambda direction, data: print(f"  [{direction}] {data.hex(' ')}", flush=True))
        if args.raw
        else None
    )
    return WatchBLEClient(
        device_name=args.name,
        device_mac=args.mac,
        os_address=os_addr,
        cached_address=cached_addr,
        scan_timeout=args.scan_timeout,
        on_push=on_push,
        raw_logger=raw_logger,
    )


async def _cmd_info(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    async with _make_ble_client(args, repo) as client:
        info = await engine.handshake(client, sync_clock=True)
    print(f"Device      : {info.name} ({info.device_mac})")
    print(f"OS Address  : {info.os_ble_address}")
    print(f"Firmware    : {info.firmware_rev}")
    print(f"Hardware    : {info.hardware_rev}")
    if info.primary_caps:
        print("\nPrimary Capabilities (0x01):")
        for k, v in info.primary_caps.model_dump().items():
            print(f"  {k:<20}: {v}")
    if info.extended_caps:
        print("\nExtended Capabilities (0x3C):")
        for k, v in info.extended_caps.model_dump().items():
            print(f"  {k:<20}: {v}")
    return 0


async def _cmd_battery(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    async with _make_ble_client(args, repo) as client:
        await engine.handshake(client, sync_clock=False)
        resp = await client.send_16b_single(CMD_BATTERY)
    reading = parse_battery_response(args.mac, resp[1:15])
    repo.upsert_battery_readings([reading])
    print(
        f"Battery : {reading.level_pct}% ({'Charging' if reading.is_charging else 'Not charging'})"
    )
    alert = evaluate_low_battery(reading)
    if alert:
        repo.upsert_alert(alert)
        print(f"WARNING : {alert.message}")
    return 0


async def _cmd_sync_time(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    now_local = datetime.datetime.now().astimezone()
    async with _make_ble_client(args, repo) as client:
        await engine.handshake(client, sync_clock=True, now_local=now_local)
    print(f"Synced watch clock to {now_local.strftime('%Y-%m-%d %H:%M:%S %Z')}.")
    return 0


async def _cmd_find(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    async with _make_ble_client(args, repo) as client:
        repo.upsert_device(
            DeviceInfoDTO(
                device_mac=args.mac, name=client.device_name, os_ble_address=client.address
            )
        )
        await client.send_16b_fire_and_forget(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD)
    print("Find Device (0x50) sent — watch should vibrate and stop automatically.")
    return 0


async def _cmd_sync(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    domains = (
        [d.strip() for d in args.only.split(",") if d.strip()]
        if args.only
        else list(ALL_SYNC_DOMAINS)
    )
    async with _make_ble_client(args, repo) as client:
        res = await engine.run_sync(
            client,
            lookback_days=args.days,
            domains=domains,
            save_raw=args.save_raw,
            compute_energy=not args.no_energy,
        )
    print(f"\nSync Run #{res.run_id} — status: {res.status.upper()}")
    for s in res.domain_stats:
        print(
            f"  {s.domain:<18} | valid={s.valid_records:<4d} | inserted={s.inserted:<4d} "
            f"| updated={s.updated:<4d} | unchanged={s.unchanged:<4d} | skipped={s.skipped_invalid}"
        )
    for alert in res.alerts:
        print(f"  [ALERT] {alert.message}")
    if res.errors:
        print("\nErrors:")
        for dom, msg in res.errors.items():
            print(f"  {dom}: {msg}")
        return 1
    return 0


async def _cmd_config(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    async with _make_ble_client(args, repo) as client:
        await engine.handshake(client, sync_clock=False)

        async def read_all() -> tuple[HRConfigDTO, bool, bool, bool]:
            hr_cfg = parse_hr_config(
                (await client.send_16b_single(CMD_HR_CONFIG, bytes([1])))[1:15]
            )
            spo2_cfg = parse_spo2_config(
                (await client.send_16b_single(CMD_SPO2_CONFIG, bytes([1])))[1:15]
            )
            stress_cfg = parse_stress_config(
                (await client.send_16b_single(CMD_STRESS_CONFIG, bytes([1])))[1:15]
            )
            hrv_cfg = parse_hrv_config(
                (await client.send_16b_single(CMD_HRV_CONFIG, bytes([1])))[1:15]
            )

            repo.upsert_device_config(
                args.mac, "hr_continuous", hr_cfg.model_dump(), hr_cfg.raw_hex
            )
            repo.upsert_device_config(
                args.mac, "spo2_timed", spo2_cfg.model_dump(), spo2_cfg.raw_hex
            )
            repo.upsert_device_config(
                args.mac, "stress_continuous", stress_cfg.model_dump(), stress_cfg.raw_hex
            )
            repo.upsert_device_config(
                args.mac, "hrv_continuous", hrv_cfg.model_dump(), hrv_cfg.raw_hex
            )

            print(
                f"  HR (0x16)     : enabled={hr_cfg.enabled}, interval={hr_cfg.interval_min}m, "
                f"low={hr_cfg.low_hr_threshold}, high={hr_cfg.high_hr_threshold}, warn_sw={hr_cfg.warning_switch}"
            )
            print(f"  SpO2 (0x2C)   : enabled={spo2_cfg.enabled}")
            print(f"  Stress (0x36) : enabled={stress_cfg.enabled}")
            print(f"  HRV (0x38)    : enabled={hrv_cfg.enabled}, interval={hrv_cfg.interval_min}m")
            return hr_cfg, spo2_cfg.enabled, stress_cfg.enabled, hrv_cfg.enabled

        print("Current watch configs:")
        hr_cur, _, _, _ = await read_all()

        if args.config_action == "set":
            if any(
                x is not None
                for x in (args.hr, args.hr_interval, args.hr_low, args.hr_high, args.hr_warn)
            ):
                new_hr = HRConfigDTO(
                    enabled=args.hr if args.hr is not None else hr_cur.enabled,
                    interval_min=(
                        args.hr_interval if args.hr_interval is not None else hr_cur.interval_min
                    ),
                    min_supported_interval=hr_cur.min_supported_interval,
                    low_hr_threshold=(
                        args.hr_low if args.hr_low is not None else hr_cur.low_hr_threshold
                    ),
                    high_hr_threshold=(
                        args.hr_high if args.hr_high is not None else hr_cur.high_hr_threshold
                    ),
                    warning_switch=(
                        (1 if args.hr_warn else 2)
                        if args.hr_warn is not None
                        else hr_cur.warning_switch
                    ),
                )
                await client.send_16b_single(CMD_HR_CONFIG, build_hr_config_write(new_hr))
            if args.spo2 is not None:
                await client.send_16b_single(CMD_SPO2_CONFIG, build_spo2_config_write(args.spo2))
            if args.stress is not None:
                await client.send_16b_single(
                    CMD_STRESS_CONFIG, build_stress_config_write(args.stress)
                )
            if args.hrv is not None:
                await client.send_16b_single(CMD_HRV_CONFIG, build_hrv_config_write(args.hrv))
            print("\nVerified updated configs:")
            await read_all()
    return 0


async def _cmd_live(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    engine = SyncEngine(repo, args.mac)
    m_type, _, label, unit = LIVE_METRICS[args.metric]
    _, tz_offset_min, _ = current_local_context()
    valid_readings: list[tuple[int, int]] = []

    def on_pkt(pkt: bytes) -> None:
        frame = parse_live_packet(pkt)
        if frame is None or frame.metric_type_code != m_type:
            return
        ts_str = time.strftime("%H:%M:%S")
        if not frame.is_stop:
            if frame.error_code != 0:
                print(
                    f"[{ts_str}] {frame.error_label} (errCode={frame.error_code}, val={frame.value})",
                    flush=True,
                )
            elif frame.value > 0:
                valid_readings.append((int(time.time()), frame.value))
                print(f"[{ts_str}] {label}: {frame.value} {unit}", flush=True)
            else:
                print(f"[{ts_str}] Measuring {label}...", flush=True)
        else:
            if frame.value > 0:
                valid_readings.append((int(time.time()), frame.value))
            print(f"[{ts_str}] Stopped {label} (final={frame.value} {unit})", flush=True)

    async with _make_ble_client(args, repo) as client:
        await engine.handshake(client, sync_clock=False)
        print(f"Starting live {label} measurement for {args.duration:.0f}s...")
        await client.stream_16b(
            CMD_LIVE_START,
            build_live_start_payload(args.metric),
            CMD_LIVE_STOP,
            build_live_stop_payload(args.metric),
            args.duration,
            on_pkt,
        )

    if valid_readings:
        ts_utc, final_val = valid_readings[-1]
        dto = PointMeasurementDTO(
            device_mac=args.mac,
            metric_type=args.metric,  # type: ignore[arg-type]
            measured_ts_utc=ts_utc,
            tz_offset_min=tz_offset_min,
            value=float(final_val),
            source="live_ble",
        )
        stats = repo.upsert_point_measurements(
            [dto], fetched_raw=1, skipped_invalid=0, domain="live_ble"
        )
        print(f"Saved live {label} ({final_val} {unit}) to database (inserted={stats.inserted}).")
    else:
        print("No valid live readings received.")
    return 0


async def _cmd_worn(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    stop_early = asyncio.Event()
    status_holder: dict[str, object] = {"state": "unknown", "bpm": None, "err_code": None}

    def on_pkt(pkt: bytes) -> None:
        frame = parse_live_packet(pkt)
        if frame is None or frame.is_stop or frame.metric_type_code != 1:
            return
        if frame.error_code != 0:
            status_holder["state"] = frame.error_label
            status_holder["err_code"] = frame.error_code
            stop_early.set()
        elif frame.value > 0:
            status_holder["state"] = "worn"
            status_holder["bpm"] = frame.value
            stop_early.set()

    async with _make_ble_client(args, repo) as client:
        repo.upsert_device(
            DeviceInfoDTO(
                device_mac=args.mac, name=client.device_name, os_ble_address=client.address
            )
        )
        # Fast check: if currently charging, it is definitely not worn
        if not args.force_ppg:
            bat_resp = await client.send_16b_single(CMD_BATTERY)
            bat = parse_battery_response(args.mac, bat_resp[1:15])
            if bat.is_charging:
                print(f"Worn: NO (currently charging at {bat.level_pct}%)")
                return 1

        print(f"Probing PPG wrist contact for up to {args.duration:.0f}s...")
        await client.stream_16b(
            CMD_LIVE_START,
            build_live_start_payload("hr"),
            CMD_LIVE_STOP,
            build_live_stop_payload("hr"),
            args.duration,
            on_pkt,
            stop_early=stop_early,
        )

    state = status_holder["state"]
    if state == "worn":
        print(f"Worn: YES (PPG lock, HR={status_holder['bpm']} bpm)")
        return 0
    if state == "not_worn":
        print(f"Worn: NO (watch reported not_worn, errCode={status_holder['err_code']})")
        return 1
    if state == "device_error":
        print(f"Worn: UNKNOWN (watch reported device_error, errCode={status_holder['err_code']})")
        return 2
    print(f"Worn: NO / UNKNOWN (no PPG wrist lock within {args.duration:.0f}s)")
    return 1


def _cmd_energy(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    target_date = args.date or datetime.date.today().isoformat()
    dtos, stats = compute_energy_score_for_date(repo, args.mac, target_date)
    scores = [d.score for d in dtos]
    print(
        f"Energy Score for {target_date}: latest={scores[-1]}, min={min(scores)}, "
        f"max={max(scores)} (inserted={stats.inserted}, updated={stats.updated}, unchanged={stats.unchanged})"
    )
    return 0


def _cmd_summary(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    target_date = args.date or datetime.date.today().isoformat()
    summary = build_daily_summary(repo, args.mac, target_date)
    print(json.dumps(summary, indent=2))
    return 0


def _cmd_history(args: argparse.Namespace) -> int:
    metric_table = {
        "hr": "heart_rate_5m",
        "steps": "activity_15m",
        "sleep": "sleep_sessions",
        "spo2": "spo2_hourly",
        "stress": "stress_30m",
        "hrv": "hrv_30m",
        "energy": "energy_scores_5m",
        "battery": "battery_readings",
    }[args.metric]
    repo = _make_repo(args)
    df = repo.read_table_df(
        metric_table, device_mac=args.mac, date_from=args.date_from, date_to=args.date_to
    )
    if df.empty:
        print(f"No rows found in {metric_table}.")
        return 0
    print(df.tail(args.limit).to_string(index=False))
    return 0


def _cmd_verify(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    report = verify_database(repo)
    print(f"Database Dialect       : {report.dialect}")
    print(
        f"Integrity Check        : {'PASS' if report.integrity_ok else 'FAIL'} ({', '.join(report.integrity_messages) or 'n/a'})"
    )
    print(f"Foreign Key Violations : {report.foreign_key_violations}")
    print(f"Accounting Mismatches  : {report.accounting_mismatches}")
    dup_total = sum(report.duplicate_violations.values())
    print(f"Duplicate Violations   : {dup_total}")
    print("\nTable Coverage:")
    for cov in report.coverage:
        span = f"{cov.min_date} .. {cov.max_date}" if cov.min_date else "-"
        print(f"  {cov.table:<24} | rows={cov.rows:<6d} | dates={span}")
    if report.recent_sync_runs:
        print("\nRecent Sync Runs:")
        for r in report.recent_sync_runs[:5]:
            lb = f"{r['lookback_days']}d" if r["lookback_days"] else "auto"
            print(
                f"  run #{r['run_id']} | status={r['status']} | lookback={lb} | err={r['error_message'] or '-'}"
            )
    print(f"\nOverall Verification   : {'PASS' if report.passed else 'FAIL'}")
    return 0 if report.passed else 1


def _cmd_export(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    out = Path(args.out)
    tables = list(EXPORTABLE_TABLES.keys()) if args.table == "all" else [args.table]
    if args.table == "all":
        out.mkdir(parents=True, exist_ok=True)
    else:
        out.parent.mkdir(parents=True, exist_ok=True)

    for tbl in tables:
        df = repo.read_table_df(
            tbl, device_mac=args.mac, date_from=args.date_from, date_to=args.date_to
        )
        dest = (out / f"{tbl}.{args.format}") if args.table == "all" else out
        if args.format == "csv":
            df.to_csv(dest, index=False)
        else:
            df.to_json(dest, orient="records", indent=2)
        print(f"Exported {len(df)} rows from {tbl} -> {dest}")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="watchctl",
        description="Local-first BLE companion for HK13_XXXX (SQLAlchemy + Pydantic + Pandas).",
    )
    parser.add_argument(
        "--name", default=DEFAULT_DEVICE_NAME, help=f"BLE name (default: {DEFAULT_DEVICE_NAME})"
    )
    parser.add_argument(
        "--mac", default=DEFAULT_DEVICE_MAC, help=f"Watch MAC (default: {DEFAULT_DEVICE_MAC})"
    )
    parser.add_argument("--address", default=None, help="Direct OS BLE address/UUID (skips scan)")
    parser.add_argument(
        "--no-cache",
        action="store_true",
        help="Skip cached OS BLE UUID and always run a fresh BLE scan",
    )
    parser.add_argument(
        "--scan-timeout", type=float, default=DEFAULT_SCAN_TIMEOUT, help="BLE scan timeout (s)"
    )
    parser.add_argument(
        "--db", default=str(DEFAULT_DB_PATH), help=f"SQLite DB path (default: {DEFAULT_DB_PATH})"
    )
    parser.add_argument(
        "--db-url", default=None, help="SQLAlchemy DB URL (overrides --db / WATCH_DB_URL)"
    )
    parser.add_argument("--raw", action="store_true", help="Print raw BLE TX/RX hex packets")

    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser(
        "info", help="Connect, read FW/HW info, decode capabilities, update devices table"
    )
    sub.add_parser("battery", help="Read battery level & charging state and persist to DB")
    sub.add_parser("sync-time", help="Sync host clock & timezone to watch (0x01)")
    sub.add_parser("find", help="Trigger Find Device vibration alert (0x50)")

    p_sync = sub.add_parser(
        "sync", help="Sync watch health history into database with zero duplicates"
    )
    p_sync.add_argument(
        "--days",
        type=int,
        default=DEFAULT_LOOKBACK_DAYS,
        help="Optional explicit lookback days (default: auto until existing DB data or end of watch buffer)",
    )
    p_sync.add_argument(
        "--only", default=None, help=f"Comma-separated subset of: {','.join(ALL_SYNC_DOMAINS)}"
    )
    p_sync.add_argument(
        "--save-raw", action="store_true", help="Archive raw hex payloads in raw_sync_payloads"
    )
    p_sync.add_argument("--no-energy", action="store_true", help="Skip Energy Score recomputation")

    p_cfg = sub.add_parser("config", help="Read or update watch continuous sensor configs")
    cfg_sub = p_cfg.add_subparsers(dest="config_action", required=True)
    cfg_sub.add_parser("get", help="Read all sensor configs from watch")
    p_cfg_set = cfg_sub.add_parser("set", help="Update sensor configs on watch")
    p_cfg_set.add_argument("--hr", type=_parse_bool, default=None)
    p_cfg_set.add_argument(
        "--hr-interval", type=int, choices=list(VALID_HR_INTERVALS), default=None
    )
    p_cfg_set.add_argument("--hr-low", type=int, default=None)
    p_cfg_set.add_argument("--hr-high", type=int, default=None)
    p_cfg_set.add_argument("--hr-warn", type=_parse_bool, default=None)
    p_cfg_set.add_argument("--spo2", type=_parse_bool, default=None)
    p_cfg_set.add_argument("--stress", type=_parse_bool, default=None)
    p_cfg_set.add_argument("--hrv", type=_parse_bool, default=None)

    p_live = sub.add_parser("live", help="Run real-time on-demand sensor measurement (0x69/0x6A)")
    p_live.add_argument("metric", choices=list(LIVE_METRICS.keys()))
    p_live.add_argument(
        "--duration", type=float, default=30.0, help="Duration in seconds (default: 30)"
    )

    p_worn = sub.add_parser(
        "worn", help="Check whether the watch is currently worn (charging + PPG 0x69 wear probe)"
    )
    p_worn.add_argument(
        "--duration",
        type=float,
        default=10.0,
        help="Max PPG probe duration in seconds (default: 10)",
    )
    p_worn.add_argument(
        "--force-ppg", action="store_true", help="Run PPG probe even if battery reports charging"
    )

    p_energy = sub.add_parser("energy", help="Compute/recompute Energy Score (BodyBattery) from DB")
    p_energy.add_argument("--date", default=None, help="Target date YYYY-MM-DD (default: today)")

    p_sum = sub.add_parser("summary", help="Print offline daily summary from DB")
    p_sum.add_argument("--date", default=None, help="Target date YYYY-MM-DD (default: today)")

    p_hist = sub.add_parser("history", help="Query stored metric history offline")
    p_hist.add_argument(
        "metric", choices=["hr", "steps", "sleep", "spo2", "stress", "hrv", "energy", "battery"]
    )
    p_hist.add_argument("--from", dest="date_from", default=None, help="Start date YYYY-MM-DD")
    p_hist.add_argument("--to", dest="date_to", default=None, help="End date YYYY-MM-DD")
    p_hist.add_argument("--limit", type=int, default=50, help="Max rows to display (default: 50)")

    sub.add_parser("verify", help="Verify DB integrity, deduplication, and sync accounting")

    p_exp = sub.add_parser("export", help="Export DB tables to CSV or JSON via Pandas")
    p_exp.add_argument("table", choices=["all", *sorted(EXPORTABLE_TABLES.keys())])
    p_exp.add_argument("--format", choices=["csv", "json"], default="csv")
    p_exp.add_argument("--out", required=True, help="Output file path (or directory if table=all)")
    p_exp.add_argument("--from", dest="date_from", default=None)
    p_exp.add_argument("--to", dest="date_to", default=None)

    return parser


def main(argv: list[str] | None = None) -> None:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "info":
            rc = asyncio.run(_cmd_info(args))
        elif args.command == "battery":
            rc = asyncio.run(_cmd_battery(args))
        elif args.command == "sync-time":
            rc = asyncio.run(_cmd_sync_time(args))
        elif args.command == "find":
            rc = asyncio.run(_cmd_find(args))
        elif args.command == "sync":
            rc = asyncio.run(_cmd_sync(args))
        elif args.command == "config":
            rc = asyncio.run(_cmd_config(args))
        elif args.command == "live":
            rc = asyncio.run(_cmd_live(args))
        elif args.command == "worn":
            rc = asyncio.run(_cmd_worn(args))
        elif args.command == "energy":
            rc = _cmd_energy(args)
        elif args.command == "summary":
            rc = _cmd_summary(args)
        elif args.command == "history":
            rc = _cmd_history(args)
        elif args.command == "verify":
            rc = _cmd_verify(args)
        elif args.command == "export":
            rc = _cmd_export(args)
        else:
            parser.error(f"Unknown command: {args.command}")
            rc = 2
        sys.exit(rc)
    except KeyboardInterrupt:
        print("\nCancelled.")
        sys.exit(130)
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()

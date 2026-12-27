"""watchctl CLI: local-first BLE companion for HK13_XXXX backed by SQLAlchemy + Pydantic + Pandas."""

from __future__ import annotations

import argparse
import asyncio
import datetime
import getpass
import json
import os
import sys
import time
from pathlib import Path

from cli.scale import handle_scale_command, register_scale_subparser
from cli.tape import (
    cmd_tape_capture,
    cmd_tape_listen,
    cmd_tape_preset,
    cmd_tape_scan,
    register_tape_ble_subparsers,
)
from core.analytics.alerts import evaluate_low_battery, evaluate_push_alert
from core.analytics.energy_score import (
    build_daily_summary,
    compute_energy_score_for_date,
)
from core.ble.discovery import normalize_mac
from core.ble.operations import factory_reset_watch, probe_watch_history_days
from core.ble.secret_store import DeviceSecretStore
from core.ble.transport import WatchBLEClient
from core.ble.wearables import (
    DRIVER_ID_QCWIRELESS_HK13,
    WearableDriverRegistry,
)
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.config import (
    DEFAULT_DB_PATH,
    DEFAULT_DEVICE_MAC,
    DEFAULT_DEVICE_NAME,
    DEFAULT_LOOKBACK_DAYS,
    DEFAULT_SCAN_TIMEOUT,
)
from core.db.migrations import migrate_v1_to_v2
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


def _make_secret_store(args: argparse.Namespace) -> DeviceSecretStore:
    raw = getattr(args, "secrets_dir", None) or os.environ.get("BLE_SECRETS_DIR")
    if raw:
        return DeviceSecretStore(Path(raw))
    return DeviceSecretStore(Path(args.db).resolve().parent / "secrets")


def _resolve_device_driver_id(
    repo: WatchRepository, device_mac: str, explicit_driver: str | None = None
) -> str:
    if explicit_driver:
        return explicit_driver.strip().lower()
    dev = repo.get_device(device_mac)
    if dev is not None and dev.driver_id:
        return dev.driver_id.strip().lower()
    return DRIVER_ID_QCWIRELESS_HK13


def _resolve_user_or_fail(repo: WatchRepository, user_ref: str | None) -> int:
    user = repo.resolve_user(user_ref)
    if user is None:
        if user_ref:
            raise ValueError(f"Profile '{user_ref}' not found.")
        raise ValueError(
            "No user profile found in database. Create one with `watchctl profile create <name>`."
        )
    return user.user_id


def _cmd_db_migrate(args: argparse.Namespace) -> int:
    report = migrate_v1_to_v2(
        args.db,
        default_user_name=args.default_user_name,
        default_user_slug=args.default_user_slug,
        timezone=args.timezone,
        dry_run=args.dry_run,
        create_backup=not args.no_backup,
    )
    mode = "DRY-RUN" if report.dry_run else "LIVE"
    if report.already_v2:
        print(f"[{mode}] Database '{report.db_path}' is already on schema v2 (no-op).")
        return 0
    print(f"[{mode}] Migration v1 -> v2 succeeded for '{report.db_path}'.")
    if report.backup_path:
        print(f"  Backup           : {report.backup_path} (sha256={report.backup_sha256})")
    print(f"  Default Profile  : #{report.default_user_id} ({report.default_user_slug})")
    print(f"  Watches Assigned : {report.devices_assigned}")
    print(f"  Integrity / FKs  : ok={report.integrity_ok}, fk_violations={report.fk_violations}")
    print(f"  Orphan Segments  : {report.orphan_sleep_segments}")
    for tbl, cnt in sorted(report.after_counts.items()):
        before = report.before_counts.get(tbl, 0)
        print(f"  {tbl:<24} : {before} -> {cnt}")
    return 0


def _cmd_profile(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    action = args.profile_action
    if action == "list":
        users = repo.list_users()
        if not users:
            print("No profiles found. Create one with `watchctl profile create <name>`.")
            return 0
        for u in users:
            watches = repo.list_user_assignments(u.user_id, active_only=True)
            star = "*" if u.is_default else " "
            print(
                f"{star} #{u.user_id:<3d} {u.slug:<16} | {u.display_name:<20} "
                f"| tz={u.timezone} | units={u.unit_system} | merge={u.merge_strategy} "
                f"| watches={len(watches)}"
            )
        return 0

    if action == "create":
        user = repo.create_user(
            display_name=args.display_name,
            slug=args.slug,
            timezone=args.timezone,
            unit_system=args.units,
            merge_strategy=args.merge_strategy,
            is_default=args.default,
        )
        print(
            f"Created profile #{user.user_id} '{user.display_name}' (slug={user.slug}, "
            f"default={bool(user.is_default)})."
        )
        return 0

    if action == "edit":
        uid = _resolve_user_or_fail(repo, args.target_user)
        kwargs: dict[str, object] = {}
        if args.display_name is not None:
            kwargs["display_name"] = args.display_name
        if args.slug is not None:
            kwargs["slug"] = args.slug
        if args.timezone is not None:
            kwargs["timezone"] = args.timezone
        if args.units is not None:
            kwargs["unit_system"] = args.units
        if args.merge_strategy is not None:
            kwargs["merge_strategy"] = args.merge_strategy
        if args.default:
            kwargs["is_default"] = True
        updated = repo.update_user(uid, **kwargs)  # type: ignore[arg-type]
        if updated is None:
            print(f"Profile '{args.target_user}' not found.", file=sys.stderr)
            return 1
        print(f"Updated profile #{updated.user_id} '{updated.display_name}' (slug={updated.slug}).")
        return 0

    if action == "use":
        uid = _resolve_user_or_fail(repo, args.target_user)
        updated = repo.update_user(uid, is_default=True)
        assert updated is not None
        print(
            f"Default profile set to #{updated.user_id} '{updated.display_name}' ({updated.slug})."
        )
        return 0

    if action == "delete":
        uid = _resolve_user_or_fail(repo, args.target_user)
        target_user = repo.get_user(uid)
        assert target_user is not None
        if not args.yes:
            print(
                f"WARNING: Deleting '{target_user.display_name}' ({target_user.slug}) is PERMANENT (forever). "
                "All health history, sleep logs, daily notes, and profile photo will be erased."
            )
            confirm = input(f"Type '{target_user.slug}' to confirm permanent deletion: ").strip()
            if confirm != target_user.slug:
                print("Cancelled.")
                return 1
        deleted, avatar_path = repo.delete_user(uid)
        if deleted and avatar_path:
            avatar_file = Path(args.db).resolve().parent / avatar_path
            if avatar_file.is_file():
                avatar_file.unlink(missing_ok=True)
        print(f"Permanently deleted profile #{uid} '{target_user.display_name}'.")
        return 0

    return 1


async def _cmd_device(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    action = args.device_action
    if action == "list":
        uid = _resolve_user_or_fail(repo, args.user) if args.user else None
        assignments = (
            repo.list_user_assignments(uid, active_only=True)
            if uid is not None
            else repo.list_all_active_assignments()
        )
        if not assignments:
            print("No active watch assignments found.")
            return 0
        for a in assignments:
            owner = repo.get_user(a.user_id)
            dev = repo.get_device(a.device_mac)
            owner_str = f"{owner.slug} (#{owner.user_id})" if owner else f"#{a.user_id}"
            name_str = dev.name if dev and dev.name else "-"
            label_str = f" [{a.label}]" if a.label else ""
            drv_str = dev.driver_id if dev and dev.driver_id else DRIVER_ID_QCWIRELESS_HK13
            iv_str = (
                f"{dev.sync_interval_minutes}m"
                if dev and dev.sync_interval_minutes is not None
                else "default"
            )
            print(
                f"  {a.device_mac} | {name_str}{label_str} | driver={drv_str} "
                f"| interval={iv_str} | owner={owner_str} | priority={a.priority}"
            )
        return 0

    if action == "add":
        uid = _resolve_user_or_fail(repo, args.user)
        mac = normalize_mac(args.target_mac)
        driver_id = (args.driver or DRIVER_ID_QCWIRELESS_HK13).strip().lower()
        existing_active = repo.get_active_assignment(mac)
        if existing_active is not None and existing_active.user_id != uid:
            owner = repo.get_user(existing_active.user_id)
            owner_name = owner.display_name if owner else f"user #{existing_active.user_id}"
            print(
                f"Error: Watch {mac} is already assigned to '{owner_name}'. Remove it there first.",
                file=sys.stderr,
            )
            return 1

        if driver_id == DRIVER_ID_ZEPP_HELIO_STRAP:
            raw_hex = args.auth_key
            if not raw_hex:
                raw_hex = getpass.getpass("Enter 32-hex-char Amazfit authKey: ").strip()
            cleaned_hex = raw_hex.strip().replace(" ", "").replace(":", "")
            if cleaned_hex.lower().startswith("0x"):
                cleaned_hex = cleaned_hex[2:]
            try:
                key_bytes = bytes.fromhex(cleaned_hex)
            except ValueError:
                print("Error: --auth-key must be valid hexadecimal.", file=sys.stderr)
                return 1
            if len(key_bytes) != 16:
                print(
                    f"Error: authKey must be 16 bytes (32 hex chars), got {len(key_bytes)} bytes.",
                    file=sys.stderr,
                )
                return 1
            store = _make_secret_store(args)
            saved_path = store.save_key(mac, key_bytes, prefix=ZEPP_SECRET_PREFIX)
            print(f"Saved authKey to {saved_path} (mode 0600).")
        else:
            should_reset = bool(args.reset)
            if not args.no_probe and not args.keep and not should_reset:
                try:
                    client = WatchBLEClient(
                        device_name=args.device_name or args.name,
                        device_mac=mac,
                        os_address=args.address,
                        scan_timeout=min(args.scan_timeout, 20.0),
                    )
                    async with client:
                        probe = await probe_watch_history_days(client, mac)
                        if probe.has_prior_data:
                            print(
                                f"Alert: Watch {mac} contains {probe.days_detected} days of prior data "
                                f"(earliest: {probe.earliest_date})."
                            )
                            ans = (
                                input("Factory reset watch (0xFF) to start fresh? [y/N]: ")
                                .strip()
                                .lower()
                            )
                            if ans in ("y", "yes"):
                                await factory_reset_watch(client)
                                print("Watch factory reset (0xFF) sent.")
                except Exception as exc:
                    print(f"Note: BLE history probe skipped ({exc}); proceeding with assignment.")
            elif should_reset:
                client = WatchBLEClient(
                    device_name=args.device_name or args.name,
                    device_mac=mac,
                    os_address=args.address,
                    scan_timeout=min(args.scan_timeout, 20.0),
                )
                async with client:
                    await factory_reset_watch(client)
                    print("Watch factory reset (0xFF) sent.")

        registry = WearableDriverRegistry()
        drv = registry.get(driver_id)
        default_name = (
            args.device_name
            if args.device_name
            else ("Amazfit Helio Strap" if driver_id == DRIVER_ID_ZEPP_HELIO_STRAP else None)
        )
        repo.set_device_driver_and_interval(
            mac,
            driver_id=driver_id,
            sync_interval_minutes=args.sync_interval,
            config_schema_json=json.dumps(drv.config_schema(), sort_keys=True),
            name=default_name,
        )
        a = repo.assign_device(
            mac,
            uid,
            label=args.label,
            priority=args.priority,
            device_name=default_name,
        )
        iv_msg = f", sync_interval={args.sync_interval}m" if args.sync_interval is not None else ""
        print(
            f"Assigned watch {a.device_mac} (driver={driver_id}{iv_msg}) "
            f"to profile #{uid} (priority={a.priority})."
        )
        return 0

    if action == "config":
        mac = normalize_mac(args.target_mac)
        driver_id = _resolve_device_driver_id(repo, mac, getattr(args, "driver", None))
        registry = WearableDriverRegistry()
        drv = registry.get(driver_id)
        if args.set_key:
            key_name, raw_val = args.set_key.split("=", 1) if "=" in args.set_key else ("", "")
            key_name = key_name.strip()
            if not key_name:
                print("Error: --set expects KEY=VALUE.", file=sys.stderr)
                return 1
            val_s = raw_val.strip().lower()
            parsed_val: object
            if val_s in ("true", "on", "yes"):
                parsed_val = True
            elif val_s in ("false", "off", "no"):
                parsed_val = False
            else:
                try:
                    parsed_val = int(val_s)
                except ValueError:
                    parsed_val = raw_val.strip()
            repo.upsert_desired_device_config(mac, key_name, {"value": parsed_val})
            print(f"Queued desired config {key_name}={parsed_val!r} for {mac} ({driver_id}).")
            return 0
        print(f"Device {mac} | driver={driver_id}")
        print(f"Schema: {json.dumps(drv.config_schema(), indent=2)}")
        actual = repo.get_device_configs(mac)
        desired = repo.get_desired_device_configs(mac)
        if actual:
            print("Actual configs:")
            for k, row in sorted(actual.items()):
                print(f"  {k}: {row.config_json}")
        if desired:
            print("Desired configs:")
            for k, drow in sorted(desired.items()):
                print(f"  {k}: {drow.config_json} (applied_utc={drow.applied_utc})")
        return 0

    if action == "remove":
        mac = normalize_mac(args.target_mac)
        uid = _resolve_user_or_fail(repo, args.user) if args.user else None
        active = repo.get_active_assignment(mac)
        if active is None:
            print(f"Watch {mac} has no active assignment.", file=sys.stderr)
            return 1

        if not args.force_without_reset:
            dev = repo.get_device(mac)
            try:
                client = WatchBLEClient(
                    device_name=(dev.name if dev and dev.name else args.name),
                    device_mac=mac,
                    os_address=args.address,
                    cached_address=dev.os_ble_address if dev else None,
                    scan_timeout=min(args.scan_timeout, 20.0),
                )
                async with client:
                    await factory_reset_watch(client)
                print(f"Watch {mac} factory reset (0xFF) sent.")
            except Exception as exc:
                print(f"Watch {mac} unreachable over BLE ({exc}).")
                ans = (
                    input(
                        "Remove from server without wiping the watch? (Server history is KEPT) [y/N]: "
                    )
                    .strip()
                    .lower()
                )
                if ans not in ("y", "yes"):
                    print("Cancelled — watch remains assigned.")
                    return 1

        repo.unassign_device(mac, user_id=uid, archive_device=args.archive)
        print(
            f"Unlinked watch {mac} and cleared pending desired configs. "
            "All server health history was preserved."
        )
        return 0

    return 1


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
    driver_id = _resolve_device_driver_id(repo, args.mac, getattr(args, "driver", None))
    registry = WearableDriverRegistry()
    driver = registry.get(driver_id)
    dev = repo.get_device(args.mac)
    cached_addr = (
        None if getattr(args, "no_cache", False) else (dev.os_ble_address if dev else None)
    )
    detail = await driver.find_device(
        device_mac=args.mac,
        device_name=(dev.name if dev and dev.name else args.name),
        os_address=args.address,
        cached_address=cached_addr,
        connect_timeout=args.scan_timeout,
        secret_store=_make_secret_store(args),
    )
    print(f"{detail} — watch should vibrate and stop automatically.")
    return 0


async def _cmd_sync(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    uid = _resolve_user_or_fail(repo, args.user) if args.user else None
    domains = (
        tuple(d.strip() for d in args.only.split(",") if d.strip())
        if args.only
        else ALL_SYNC_DOMAINS
    )
    driver_id = _resolve_device_driver_id(repo, args.mac, getattr(args, "driver", None))
    if driver_id == DRIVER_ID_QCWIRELESS_HK13 and (args.raw or args.save_raw or args.no_energy):
        engine = SyncEngine(repo, args.mac, user_id=uid)
        async with _make_ble_client(args, repo) as client:
            res = await engine.run_sync(
                client,
                lookback_days=args.days,
                domains=list(domains),
                save_raw=args.save_raw,
                compute_energy=not args.no_energy,
            )
    else:
        registry = WearableDriverRegistry()
        driver = registry.get(driver_id)
        dev = repo.get_device(args.mac)
        cached_addr = (
            None if getattr(args, "no_cache", False) else (dev.os_ble_address if dev else None)
        )
        res = await driver.sync(
            repo,
            device_mac=args.mac,
            device_name=(dev.name if dev and dev.name else args.name),
            os_address=args.address,
            cached_address=cached_addr,
            user_id=uid,
            connect_timeout=args.scan_timeout,
            lookback_days=args.days,
            domains=domains,
            secret_store=_make_secret_store(args),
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
    uid = _resolve_user_or_fail(repo, args.user)
    target_date = args.date or datetime.date.today().isoformat()
    dtos, stats = compute_energy_score_for_date(repo, uid, target_date)
    scores = [d.score for d in dtos]
    if scores:
        print(
            f"Energy Score for {target_date}: latest={scores[-1]}, min={min(scores)}, "
            f"max={max(scores)} (inserted={stats.inserted}, updated={stats.updated}, unchanged={stats.unchanged})"
        )
    else:
        print(f"No energy slots computed for {target_date}.")
    return 0


def _cmd_summary(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    uid = _resolve_user_or_fail(repo, args.user)
    target_date = args.date or datetime.date.today().isoformat()
    summary = build_daily_summary(repo, uid, target_date)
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
    uid = _resolve_user_or_fail(repo, args.user) if metric_table != "battery_readings" else None
    df = repo.read_table_df(
        metric_table,
        user_id=uid,
        device_mac=args.mac if metric_table == "battery_readings" else None,
        date_from=args.date_from,
        date_to=args.date_to,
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
    uid = _resolve_user_or_fail(repo, args.user) if args.user else None
    out = Path(args.out)
    tables = list(EXPORTABLE_TABLES.keys()) if args.table == "all" else [args.table]
    if args.table == "all":
        out.mkdir(parents=True, exist_ok=True)
    else:
        out.parent.mkdir(parents=True, exist_ok=True)

    for tbl in tables:
        df = repo.read_table_df(
            tbl,
            user_id=uid,
            date_from=args.date_from,
            date_to=args.date_to,
        )
        dest = (out / f"{tbl}.{args.format}") if args.table == "all" else out
        if args.format == "csv":
            df.to_csv(dest, index=False)
        else:
            df.to_json(dest, orient="records", indent=2)
        print(f"Exported {len(df)} rows from {tbl} -> {dest}")
    return 0


def _cmd_body(args: argparse.Namespace) -> int:
    repo = _make_repo(args)
    uid = _resolve_user_or_fail(repo, args.user)
    today_iso = datetime.date.today().isoformat()

    if args.body_metric == "weight":
        if args.body_action == "add":
            local_date = datetime.date.fromisoformat(args.date or today_iso).isoformat()
            row = repo.create_body_weight_log(
                user_id=uid,
                local_date=local_date,
                weight_kg=args.kg,
                body_fat_pct=args.body_fat,
                notes=args.notes or "",
            )
            fat_s = f" | BF {row.body_fat_pct:.1f}%" if row.body_fat_pct is not None else ""
            print(f"Logged weight #{row.log_id}: {row.local_date} {row.weight_kg:.2f} kg{fat_s}")
            return 0
        if args.body_action == "list":
            rows = repo.list_body_weight_logs(
                uid, from_date=args.date_from, to_date=args.date_to, limit=args.limit
            )
            if not rows:
                print("No weight logs found.")
                return 0
            for r in rows:
                fat_s = f"  BF={r.body_fat_pct:.1f}%" if r.body_fat_pct is not None else ""
                note_s = f"  ({r.notes})" if r.notes else ""
                print(f"#{r.log_id:<4d} {r.local_date}  {r.weight_kg:6.2f} kg{fat_s}{note_s}")
            return 0
        if args.body_action == "scan":
            return asyncio.run(cmd_tape_scan(args))
        if args.body_action == "listen":
            return asyncio.run(cmd_tape_listen(args))
        if args.body_action == "capture":
            return asyncio.run(cmd_tape_capture(args))
        if args.body_action == "preset":
            return asyncio.run(cmd_tape_preset(args))
        if args.body_action == "delete":
            ok = repo.delete_body_weight_log(args.log_id, user_id=uid)
            if not ok:
                print(f"Weight log #{args.log_id} not found for this profile.", file=sys.stderr)
                return 1
            print(f"Deleted weight log #{args.log_id}.")
            return 0

    if args.body_metric == "height":
        if args.body_action == "add":
            local_date = datetime.date.fromisoformat(args.date or today_iso).isoformat()
            h_row = repo.create_body_height_log(
                user_id=uid,
                local_date=local_date,
                height_cm=args.cm,
                notes=args.notes or "",
            )
            print(f"Logged height #{h_row.log_id}: {h_row.local_date} {h_row.height_cm:.1f} cm")
            return 0
        if args.body_action == "list":
            h_rows = repo.list_body_height_logs(
                uid, from_date=args.date_from, to_date=args.date_to, limit=args.limit
            )
            if not h_rows:
                print("No height logs found.")
                return 0
            for hr in h_rows:
                note_s = f"  ({hr.notes})" if hr.notes else ""
                print(f"#{hr.log_id:<4d} {hr.local_date}  {hr.height_cm:6.1f} cm{note_s}")
            return 0
        if args.body_action == "scan":
            return asyncio.run(cmd_tape_scan(args))
        if args.body_action == "listen":
            return asyncio.run(cmd_tape_listen(args))
        if args.body_action == "capture":
            return asyncio.run(cmd_tape_capture(args))
        if args.body_action == "preset":
            return asyncio.run(cmd_tape_preset(args))
        if args.body_action == "delete":
            ok = repo.delete_body_height_log(args.log_id, user_id=uid)
            if not ok:
                print(f"Height log #{args.log_id} not found for this profile.", file=sys.stderr)
                return 1
            print(f"Deleted height log #{args.log_id}.")
            return 0

    if args.body_metric == "tape":
        from core.queries.schemas import TAPE_ALL_PART_KEYS, resolve_profile_units
        from core.queries.tape import query_body_measurement_sessions

        with repo.session() as sess:
            user = repo.get_user(uid)
            _, _, tape_unit = resolve_profile_units(
                user.unit_system if user else "metric",
                user.weight_unit if user else None,
                user.height_unit if user else None,
                user.tape_unit if user else None,
            )

        if args.body_action == "add":
            eff_unit = args.unit or tape_unit
            parts_cm: dict[str, float] = {}
            for spec in args.parts:
                if "=" not in spec:
                    print(f"Invalid --part '{spec}'. Use key=value.", file=sys.stderr)
                    return 2
                pkey, raw_val = spec.split("=", 1)
                pkey = pkey.strip()
                if pkey not in TAPE_ALL_PART_KEYS:
                    print(
                        f"Unknown part '{pkey}'. Valid: {', '.join(TAPE_ALL_PART_KEYS)}",
                        file=sys.stderr,
                    )
                    return 2
                val = float(raw_val)
                parts_cm[pkey] = round(val * 2.54 if eff_unit == "in" else val, 2)
            local_date = datetime.date.fromisoformat(args.date or today_iso).isoformat()
            sess_row, meas_rows = repo.create_body_measurement_session(
                user_id=uid,
                local_date=local_date,
                parts=parts_cm,
                notes=args.notes or "",
            )
            print(
                f"Logged tape session #{sess_row.session_id}: "
                f"{sess_row.local_date} ({len(meas_rows)} parts)"
            )
            return 0
        if args.body_action == "list":
            with repo.session() as sess:
                sessions, _ = query_body_measurement_sessions(
                    sess, uid, from_date=args.date_from, to_date=args.date_to, limit=args.limit
                )
            if not sessions:
                print("No tape measurement sessions found.")
                return 0
            for s in sessions:
                parts_s = ", ".join(
                    f"{k}={v / 2.54:.1f}in" if tape_unit == "in" else f"{k}={v:.1f}cm"
                    for k, v in s.parts.items()
                )
                print(f"#{s.session_id:<4d} {s.local_date}  [{s.source}]  {parts_s}")
            return 0
        if args.body_action == "scan":
            return asyncio.run(cmd_tape_scan(args))
        if args.body_action == "listen":
            return asyncio.run(cmd_tape_listen(args))
        if args.body_action == "capture":
            return asyncio.run(cmd_tape_capture(args))
        if args.body_action == "preset":
            return asyncio.run(cmd_tape_preset(args))
        if args.body_action == "delete":
            ok = repo.delete_body_measurement_session(args.session_id, user_id=uid)
            if not ok:
                print(
                    f"Tape session #{args.session_id} not found for this profile.",
                    file=sys.stderr,
                )
                return 1
            print(f"Deleted tape session #{args.session_id}.")
            return 0

    return 2


def _cmd_diet(args: argparse.Namespace) -> int:
    import time as _time
    import uuid as _uuid

    from sqlalchemy import select as _select

    from core.db.models import MealEntry, NutritionGoal
    from core.queries.diet import (
        compute_default_nutrition_goal,
        get_active_nutrition_goal,
        query_diet_day,
        query_diet_range,
        query_smart_food_items,
    )
    from core.sync.mobile import ensure_alcohol_daily_note_tag

    repo = _make_repo(args)
    uid = _resolve_user_or_fail(repo, args.user)
    today_iso = datetime.date.today().isoformat()

    if args.diet_action == "summary":
        anchor = datetime.date.fromisoformat(args.date or today_iso)
        from_date = (anchor - datetime.timedelta(days=max(1, args.days) - 1)).isoformat()
        with repo.session() as sess:
            day = query_diet_day(sess, uid, anchor.isoformat())
            rng = query_diet_range(sess, uid, from_date=from_date, to_date=anchor.isoformat())
        gs = day.goal_summary
        t = day.totals
        print(
            f"Diet Summary ({day.local_date}) | Goal: {gs.goal_type} "
            f"| {t.kcal:.0f} / {gs.effective_target_kcal:.0f} kcal "
            f"({gs.remaining_kcal:+.0f} rem) | {gs.alert_polarity}"
        )
        print(
            f"Macros: P {t.protein_g:.1f}/{gs.target_protein_g:.0f}g · "
            f"C {t.carbs_g:.1f}g · F {t.fat_g:.1f}g · Water {t.water_ml}ml"
        )
        if rng.avg_kcal is not None:
            print(
                f"{args.days}D Avg ({rng.logged_days}/{args.days}d): "
                f"{rng.avg_kcal:.0f} kcal/day · P {rng.avg_protein_g or 0:.1f}g"
            )
        if rng.adaptive_tdee.status == "ok" and rng.adaptive_tdee.adaptive_tdee_kcal is not None:
            print(
                f"Adaptive TDEE: {rng.adaptive_tdee.adaptive_tdee_kcal:.0f} kcal/day "
                f"(rec. target {rng.adaptive_tdee.recommended_target_kcal or gs.target_kcal:.0f} kcal)"
            )
        return 0

    if args.diet_action == "log":
        local_date = datetime.date.fromisoformat(args.date or today_iso).isoformat()
        now = int(_time.time())
        with repo.session() as sess, sess.begin():
            row = MealEntry(
                user_id=uid,
                client_uuid=str(_uuid.uuid4()),
                local_date=local_date,
                logged_ts_utc=now,
                meal_type=args.meal,
                name=args.name.strip(),
                quantity_mult=1.0,
                serving_label=args.serving.strip() or "1 serving",
                kcal=float(args.kcal),
                protein_g=args.protein,
                carbs_g=args.carbs,
                fat_g=args.fat,
                alcohol_kcal=args.alcohol_kcal,
                source="manual",
                notes=(args.notes or "").strip(),
                created_utc=now,
                updated_utc=now,
            )
            sess.add(row)
            sess.flush()
            if (args.alcohol_kcal or 0.0) > 0:
                ensure_alcohol_daily_note_tag(sess, user_id=uid, local_date=local_date, now_utc=now)
            print(
                f"Logged meal #{row.entry_id} ({row.local_date} {row.meal_type}): "
                f"{row.name} — {row.kcal:.0f} kcal"
            )
        return 0

    if args.diet_action == "goals":
        has_updates = any(
            v is not None
            for v in (
                args.goal_type,
                args.kcal,
                args.protein,
                args.carbs,
                args.fat,
                args.rate,
                args.body_fat,
                args.eatback,
                args.water_goal,
            )
        )
        if not has_updates:
            with repo.session() as sess:
                g = get_active_nutrition_goal(sess, uid)
            print(
                f"Goal: {g.goal_type} | {g.target_kcal:.0f} kcal | P {g.target_protein_g:.0f}g "
                f"| Rate {g.target_rate_kg_per_week:+.2f} kg/wk | Eat-back {g.workout_eatback_pct}% "
                f"| Water {g.water_goal_ml} ml"
            )
            return 0

        now = int(_time.time())
        with repo.session() as sess, sess.begin():
            cur = get_active_nutrition_goal(sess, uid)
            goal_type = args.goal_type or cur.goal_type
            defaults = compute_default_nutrition_goal(
                user_id=uid,
                goal_type=goal_type,
                target_rate_kg_per_week=args.rate,
                target_body_fat_pct=args.body_fat,
                workout_eatback_pct=(
                    args.eatback if args.eatback is not None else cur.workout_eatback_pct
                ),
            )
            existing = (
                sess.execute(
                    _select(NutritionGoal).where(
                        NutritionGoal.user_id == uid,
                        NutritionGoal.deleted_utc.is_(None),
                        NutritionGoal.is_active == 1,
                    )
                )
                .scalars()
                .all()
            )
            for old in existing:
                old.is_active = 0
                old.updated_utc = now

            new_g = NutritionGoal(
                user_id=uid,
                client_uuid=str(_uuid.uuid4()),
                goal_type=goal_type,
                target_rate_kg_per_week=(
                    args.rate if args.rate is not None else defaults.target_rate_kg_per_week
                ),
                target_body_fat_pct=(
                    args.body_fat if args.body_fat is not None else cur.target_body_fat_pct
                ),
                target_kcal=args.kcal if args.kcal is not None else cur.target_kcal,
                target_protein_g=args.protein if args.protein is not None else cur.target_protein_g,
                target_carbs_g=args.carbs if args.carbs is not None else cur.target_carbs_g,
                target_fat_g=args.fat if args.fat is not None else cur.target_fat_g,
                workout_eatback_pct=(
                    args.eatback if args.eatback is not None else cur.workout_eatback_pct
                ),
                water_goal_ml=(
                    args.water_goal if args.water_goal is not None else cur.water_goal_ml
                ),
                is_active=1,
                created_utc=now,
                updated_utc=now,
            )
            sess.add(new_g)
            sess.flush()
            print(
                f"Updated goal #{new_g.goal_id}: {new_g.goal_type} | {new_g.target_kcal:.0f} kcal "
                f"| P {new_g.target_protein_g:.0f}g"
            )
        return 0

    if args.diet_action == "foods":
        with repo.session() as sess:
            foods = query_smart_food_items(
                sess,
                uid,
                query=args.query,
                favorites_only=args.favorites,
                limit=args.limit,
            )
        if not foods:
            print("No food items found.")
            return 0
        for f in foods:
            fav = "★ " if f.is_favorite else "  "
            prot = f" P={f.protein_g:.1f}g" if f.protein_g is not None else ""
            print(
                f"{fav}#{f.food_id:<4d} {f.name} ({f.serving_size_label}) — {f.kcal:.0f} kcal{prot}"
            )
        return 0

    return 2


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
    parser.add_argument(
        "--secrets-dir",
        default=None,
        help="Directory for chmod 600 BLE device keys (default: BLE_SECRETS_DIR or <db_dir>/secrets)",
    )
    parser.add_argument(
        "--driver",
        choices=[DRIVER_ID_QCWIRELESS_HK13, DRIVER_ID_ZEPP_HELIO_STRAP],
        default=None,
        help="Optional explicit wearable driver override",
    )
    parser.add_argument(
        "--user",
        default=None,
        help="Target user profile slug or ID (default: server default profile)",
    )
    parser.add_argument("--raw", action="store_true", help="Print raw BLE TX/RX hex packets")

    sub = parser.add_subparsers(dest="command", required=True)

    p_db = sub.add_parser("db", help="Database maintenance and schema migrations")
    db_sub = p_db.add_subparsers(dest="db_action", required=True)
    p_mig = db_sub.add_parser(
        "migrate", help="Upgrade a legacy v1 database to v2 multi-user schema"
    )
    p_mig.add_argument("--dry-run", action="store_true", help="Test migration on a copy first")
    p_mig.add_argument("--default-user-name", default="Default", help="Display name for user #1")
    p_mig.add_argument("--default-user-slug", default="default", help="Slug for user #1")
    p_mig.add_argument("--timezone", default=None, help="Timezone (default: server TZ or UTC)")
    p_mig.add_argument(
        "--no-backup", action="store_true", help="Skip timestamped pre-migration backup"
    )

    p_prof = sub.add_parser("profile", help="Manage user profiles")
    prof_sub = p_prof.add_subparsers(dest="profile_action", required=True)
    prof_sub.add_parser("list", help="List all user profiles")
    p_pc = prof_sub.add_parser("create", help="Create a new user profile")
    p_pc.add_argument("display_name", help="Profile display name")
    p_pc.add_argument("--slug", default=None, help="URL/CLI slug (auto-generated if omitted)")
    p_pc.add_argument("--timezone", default="UTC", help="IANA timezone")
    p_pc.add_argument("--units", choices=["metric", "imperial"], default="metric")
    p_pc.add_argument("--merge-strategy", choices=["max", "priority", "average"], default="max")
    p_pc.add_argument("--default", action="store_true", help="Set as default profile")

    p_pe = prof_sub.add_parser("edit", help="Edit an existing user profile")
    p_pe.add_argument("target_user", help="Profile slug or ID")
    p_pe.add_argument("--display-name", default=None)
    p_pe.add_argument("--slug", default=None)
    p_pe.add_argument("--timezone", default=None)
    p_pe.add_argument("--units", choices=["metric", "imperial"], default=None)
    p_pe.add_argument("--merge-strategy", choices=["max", "priority", "average"], default=None)
    p_pe.add_argument("--default", action="store_true", help="Promote to default profile")

    p_pu = prof_sub.add_parser("use", help="Set the default profile")
    p_pu.add_argument("target_user", help="Profile slug or ID")

    p_pd = prof_sub.add_parser(
        "delete", help="Permanently delete a profile and all its health data"
    )
    p_pd.add_argument("target_user", help="Profile slug or ID")
    p_pd.add_argument("--yes", action="store_true", help="Skip interactive confirmation prompt")

    p_dev = sub.add_parser("device", help="Manage per-profile watch assignments")
    dev_sub = p_dev.add_subparsers(dest="device_action", required=True)
    dev_sub.add_parser("list", help="List active watch assignments")
    p_da = dev_sub.add_parser("add", help="Assign a watch to a user profile")
    p_da.add_argument("target_mac", help="Watch Bluetooth MAC address")
    p_da.add_argument(
        "--driver",
        choices=[DRIVER_ID_QCWIRELESS_HK13, DRIVER_ID_ZEPP_HELIO_STRAP],
        default=DRIVER_ID_QCWIRELESS_HK13,
        help="Wearable BLE driver (default: qcwireless_hk13)",
    )
    p_da.add_argument(
        "--sync-interval",
        type=int,
        default=None,
        help="Per-device sync interval in minutes (default: server SYNC_INTERVAL_SEC)",
    )
    p_da.add_argument(
        "--auth-key",
        default=None,
        help="32-hex-char Amazfit authKey (stored in chmod 600 secrets dir; prompted if omitted)",
    )
    p_da.add_argument("--device-name", default=None, help="Watch BLE advertised name")
    p_da.add_argument("--label", default=None, help="Friendly nickname (e.g. 'Sleep Band')")
    p_da.add_argument("--priority", type=int, default=100, help="Merge priority (lower = higher)")
    p_da.add_argument("--reset", action="store_true", help="Factory reset (0xFF) before assigning")
    p_da.add_argument("--keep", action="store_true", help="Keep existing data without prompting")
    p_da.add_argument("--no-probe", action="store_true", help="Skip BLE >1d history probe")

    p_dc = dev_sub.add_parser(
        "config", help="View schema or queue desired sensor config for a watch"
    )
    p_dc.add_argument("target_mac", help="Watch Bluetooth MAC address")
    p_dc.add_argument(
        "--set",
        dest="set_key",
        default=None,
        help="Queue a desired config key as KEY=VALUE (e.g. spo2_auto=true)",
    )

    p_dr = dev_sub.add_parser(
        "remove", help="Unlink a watch (attempts 0xFF reset; keeps server history)"
    )
    p_dr.add_argument("target_mac", help="Watch Bluetooth MAC address")
    p_dr.add_argument(
        "--force-without-reset",
        action="store_true",
        help="Skip BLE 0xFF factory reset and unlink immediately",
    )
    p_dr.add_argument("--archive", action="store_true", help="Mark device as archived")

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

    p_body = sub.add_parser("body", help="Manage dated body weight and height logs per profile")
    body_sub = p_body.add_subparsers(dest="body_metric", required=True)

    p_bw = body_sub.add_parser("weight", help="Log, list, or delete body weight entries")
    bw_sub = p_bw.add_subparsers(dest="body_action", required=True)
    p_bw_add = bw_sub.add_parser("add", help="Add a dated weight log (kg)")
    p_bw_add.add_argument("kg", type=float, help="Weight in kg")
    p_bw_add.add_argument("--date", default=None, help="Date YYYY-MM-DD (default: today)")
    p_bw_add.add_argument(
        "--body-fat", type=float, default=None, help="Optional body fat percentage"
    )
    p_bw_add.add_argument("--notes", default="", help="Optional notes")
    p_bw_list = bw_sub.add_parser("list", help="List weight logs")
    p_bw_list.add_argument("--from", dest="date_from", default=None)
    p_bw_list.add_argument("--to", dest="date_to", default=None)
    p_bw_list.add_argument("--limit", type=int, default=30)
    p_bw_del = bw_sub.add_parser("delete", help="Delete a weight log by ID")
    p_bw_del.add_argument("log_id", type=int)

    p_bh = body_sub.add_parser("height", help="Log, list, or delete body height entries")
    bh_sub = p_bh.add_subparsers(dest="body_action", required=True)
    p_bh_add = bh_sub.add_parser("add", help="Add a dated height log (cm)")
    p_bh_add.add_argument("cm", type=float, help="Height in cm")
    p_bh_add.add_argument("--date", default=None, help="Date YYYY-MM-DD (default: today)")
    p_bh_add.add_argument("--notes", default="", help="Optional notes")
    p_bh_list = bh_sub.add_parser("list", help="List height logs")
    p_bh_list.add_argument("--from", dest="date_from", default=None)
    p_bh_list.add_argument("--to", dest="date_to", default=None)
    p_bh_list.add_argument("--limit", type=int, default=30)
    p_bh_del = bh_sub.add_parser("delete", help="Delete a height log by ID")
    p_bh_del.add_argument("log_id", type=int)

    p_bt = body_sub.add_parser("tape", help="Log, list, or delete body tape measurement sessions")
    bt_sub = p_bt.add_subparsers(dest="body_action", required=True)
    p_bt_add = bt_sub.add_parser("add", help="Add a dated tape measurement session")
    p_bt_add.add_argument(
        "--part",
        dest="parts",
        action="append",
        required=True,
        help="Part key=value (e.g. --part waist=82.5 --part hip=96.0)",
    )
    p_bt_add.add_argument("--unit", choices=["cm", "in"], default=None)
    p_bt_add.add_argument("--date", default=None, help="Date YYYY-MM-DD (default: today)")
    p_bt_add.add_argument("--notes", default="", help="Optional notes")
    p_bt_list = bt_sub.add_parser("list", help="List tape measurement sessions")
    p_bt_list.add_argument("--from", dest="date_from", default=None)
    p_bt_list.add_argument("--to", dest="date_to", default=None)
    p_bt_list.add_argument("--limit", type=int, default=30)
    p_bt_del = bt_sub.add_parser("delete", help="Delete a tape session by ID")
    p_bt_del.add_argument("session_id", type=int)
    register_tape_ble_subparsers(bt_sub)

    p_diet = sub.add_parser("diet", help="Inspect or log diet, nutrition goals, and food library")
    diet_sub = p_diet.add_subparsers(dest="diet_action", required=True)

    p_ds = diet_sub.add_parser("summary", help="Show daily & multi-day diet summary")
    p_ds.add_argument("--days", type=int, default=7)
    p_ds.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD (default: today)")

    p_dl = diet_sub.add_parser("log", help="Log a meal entry")
    p_dl.add_argument(
        "--meal",
        choices=["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"],
        default="snack",
    )
    p_dl.add_argument("--name", required=True)
    p_dl.add_argument("--kcal", type=float, required=True)
    p_dl.add_argument("--protein", type=float, default=None)
    p_dl.add_argument("--carbs", type=float, default=None)
    p_dl.add_argument("--fat", type=float, default=None)
    p_dl.add_argument("--alcohol-kcal", type=float, default=None)
    p_dl.add_argument("--serving", default="1 serving")
    p_dl.add_argument("--date", default=None, help="YYYY-MM-DD (default: today)")
    p_dl.add_argument("--notes", default="")

    p_dg = diet_sub.add_parser("goals", help="Show or update nutrition goals")
    p_dg.add_argument(
        "--goal-type",
        choices=["fat_loss", "lean_bulk", "recomp", "maintenance", "performance"],
        default=None,
    )
    p_dg.add_argument("--kcal", type=float, default=None)
    p_dg.add_argument("--protein", type=float, default=None)
    p_dg.add_argument("--carbs", type=float, default=None)
    p_dg.add_argument("--fat", type=float, default=None)
    p_dg.add_argument("--rate", type=float, default=None)
    p_dg.add_argument("--body-fat", type=float, default=None)
    p_dg.add_argument("--eatback", type=int, choices=[0, 50], default=None)
    p_dg.add_argument("--water-goal", type=int, default=None)

    p_df = diet_sub.add_parser("foods", help="List personal food library items")
    p_df.add_argument("--q", dest="query", default=None)
    p_df.add_argument("--favorites", action="store_true")
    p_df.add_argument("--limit", type=int, default=30)

    register_scale_subparser(sub)

    return parser


def main(argv: list[str] | None = None) -> None:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "db":
            if args.db_action == "migrate":
                rc = _cmd_db_migrate(args)
            else:
                parser.error(f"Unknown db action: {args.db_action}")
                rc = 2
        elif args.command == "profile":
            rc = _cmd_profile(args)
        elif args.command == "device":
            rc = asyncio.run(_cmd_device(args))
        elif args.command == "info":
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
        elif args.command == "body":
            rc = _cmd_body(args)
        elif args.command == "diet":
            rc = _cmd_diet(args)
        elif args.command == "scale":
            rc = asyncio.run(handle_scale_command(args))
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

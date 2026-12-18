"""`watchctl scale` subcommands for BLE smart scale onboarding, sync, and diagnostics."""

from __future__ import annotations

import argparse
import datetime as dt
from pathlib import Path
from typing import Any

from bleak import BleakClient, BleakScanner

from core.ble.discovery import normalize_mac, resolve_ble_adapter
from core.ble.scales import (
    ScaleSecretStore,
    get_scale_driver,
    match_scale_driver,
)
from core.ble.scales.omron_wlp import BleakScaleTransport
from core.config import DEFAULT_BLE_ADAPTER
from core.db.connection import build_engine
from core.db.repository import WatchRepository, compute_profile_sync_hash


def _default_secrets_dir(db_path: Path | str | None) -> Path:
    if db_path is not None:
        return Path(db_path).parent / "secrets"
    return Path("data/secrets")


def _open_repo(args: argparse.Namespace) -> WatchRepository:
    engine = build_engine(
        db_path=getattr(args, "db", None),
        db_url=getattr(args, "db_url", None),
    )
    return WatchRepository(engine)


async def scan_scales(
    *,
    timeout: float = 10.0,
    adapter: str | None = DEFAULT_BLE_ADAPTER,
) -> list[dict[str, Any]]:
    resolved_adapter = await resolve_ble_adapter(adapter)
    kwargs: dict[str, Any] = {"timeout": timeout, "return_adv": True}
    if resolved_adapter is not None:
        kwargs["adapter"] = resolved_adapter
    discovered = await BleakScanner.discover(**kwargs)
    matches: list[dict[str, Any]] = []
    for dev, adv in discovered.values():  # type: ignore[union-attr]
        driver = match_scale_driver(
            dev.name or adv.local_name,
            dict(adv.manufacturer_data or {}),
            list(adv.service_uuids or []),
        )
        if driver is not None:
            matches.append(
                {
                    "address": dev.address,
                    "name": dev.name or adv.local_name or "",
                    "rssi": adv.rssi,
                    "driver_id": driver.driver_id,
                    "display_name": driver.display_name,
                }
            )
    return matches


async def _connect_scale(
    address: str,
    *,
    adapter: str | None = DEFAULT_BLE_ADAPTER,
    timeout: float = 20.0,
) -> BleakClient:
    resolved_adapter = await resolve_ble_adapter(adapter)
    kwargs: dict[str, Any] = {"timeout": timeout}
    if resolved_adapter is not None:
        kwargs["adapter"] = resolved_adapter
    return BleakClient(address, **kwargs)


def register_scale_subparser(sub: argparse._SubParsersAction[argparse.ArgumentParser]) -> None:
    p_scale = sub.add_parser("scale", help="Manage and troubleshoot BLE smart scales")
    scale_sub = p_scale.add_subparsers(dest="scale_action", required=True)

    p_scan = scale_sub.add_parser("scan", help="Scan for supported BLE smart scales")
    p_scan.add_argument("--timeout", type=float, default=10.0, help="Scan timeout seconds")

    for action_name, help_text in (
        ("pair", "Pair a BLE smart scale and program its 16-byte WLP key"),
        ("repair", "Re-pair a BLE smart scale and overwrite its stored WLP key"),
    ):
        p_pair = scale_sub.add_parser(action_name, help=help_text)
        p_pair.add_argument("--mac", required=True, help="Scale Bluetooth MAC address")
        p_pair.add_argument("--name", default=None, help="Optional display name")
        p_pair.add_argument("--driver", default="omron_krd703t_wlp", help="Scale driver ID")
        p_pair.add_argument("--secrets-dir", type=Path, default=None, help="Secret key directory")

    p_sync = scale_sub.add_parser("sync", help="Trigger an immediate BLE scale readout")
    p_sync.add_argument("--mac", default=None, help="Scale MAC (defaults to first registered)")
    p_sync.add_argument("--secrets-dir", type=Path, default=None, help="Secret key directory")

    p_insp = scale_sub.add_parser(
        "inspect", help="Inspect GATT services, battery, unlock status, and EEPROM header"
    )
    p_insp.add_argument("--mac", required=True, help="Scale MAC address")
    p_insp.add_argument("--records", action="store_true", help="Also decode stored slot records")
    p_insp.add_argument("--driver", default="omron_krd703t_wlp", help="Scale driver ID")
    p_insp.add_argument("--secrets-dir", type=Path, default=None, help="Secret key directory")

    p_map = scale_sub.add_parser("map-slot", help="Map a scale slot (1..4) to a user profile")
    p_map.add_argument("slot", type=int, choices=[1, 2, 3, 4], help="Scale user slot (1..4)")
    p_map.add_argument("--mac", default=None, help="Scale MAC (defaults to first registered)")
    p_map.add_argument("--user", default=None, help="User slug/ID (omit with --unbind)")
    p_map.add_argument("--unbind", action="store_true", help="Clear user mapping for this slot")
    p_map.add_argument(
        "--since",
        default=None,
        help="Ignore records before YYYY-MM-DD (watermark)",
    )

    p_set = scale_sub.add_parser("settings", help="View or update scale battery-saving policy")
    p_set.add_argument("--mac", default=None, help="Scale MAC (defaults to first registered)")
    p_set.add_argument("--interval", type=int, default=None, help="Check interval (minutes)")
    p_set.add_argument(
        "--cooldown",
        type=int,
        default=None,
        help="Post-new-data cooldown (minutes, 0..1440)",
    )
    p_set.add_argument("--max-attempts", type=int, default=None, help="Max daily attempts")

    p_push = scale_sub.add_parser(
        "push-profile", help="Push mapped user profile metadata to scale slot via 0x181C UDS"
    )
    p_push.add_argument("slot", type=int, choices=[1, 2, 3, 4], help="Scale user slot (1..4)")
    p_push.add_argument("--mac", default=None, help="Scale MAC (defaults to first registered)")
    p_push.add_argument(
        "--dry-run",
        action="store_true",
        help="Check profile sync status without connecting over BLE",
    )


def _resolve_scale_mac(repo: WatchRepository, mac_arg: str | None) -> str:
    if mac_arg:
        return normalize_mac(mac_arg)
    scales = repo.list_scale_devices()
    if not scales:
        raise ValueError("No registered BLE smart scales found. Pass --mac or pair first.")
    return scales[0].device_mac


async def handle_scale_command(args: argparse.Namespace) -> int:
    action = args.scale_action
    adapter = getattr(args, "adapter", DEFAULT_BLE_ADAPTER)

    if action == "scan":
        found = await scan_scales(timeout=args.timeout, adapter=adapter)
        if not found:
            print("No supported BLE smart scales found.")
            return 0
        for item in found:
            print(
                f"{item['address']} | {item['name'] or '-'} | "
                f"RSSI={item['rssi']} | driver={item['driver_id']}"
            )
        return 0

    repo = _open_repo(args)
    secrets_dir = getattr(args, "secrets_dir", None) or _default_secrets_dir(
        getattr(args, "db", None)
    )
    store = ScaleSecretStore(secrets_dir)

    if action in ("pair", "repair"):
        mac = normalize_mac(args.mac)
        driver = get_scale_driver(args.driver)
        if driver is None:
            raise ValueError(f"Unknown scale driver: {args.driver}")
        async with await _connect_scale(mac, adapter=adapter) as client:
            transport = BleakScaleTransport(client)
            await driver.pair(transport, store, mac)
        repo.register_scale_device(mac, name=args.name, driver_id=driver.driver_id)
        print(f"Scale {mac} paired ({driver.driver_id}); WLP key saved in {store.key_path(mac)}.")
        return 0

    if action == "sync":
        mac = _resolve_scale_mac(repo, args.mac)
        dev = repo.get_device(mac)
        driver = get_scale_driver((dev.driver_id if dev else None) or "omron_krd703t_wlp")
        if driver is None:
            raise ValueError("Scale driver not registered.")
        default_user = repo.get_default_user()
        tz_name = default_user.timezone if default_user else "UTC"
        async with await _connect_scale(mac, adapter=adapter) as client:
            transport = BleakScaleTransport(client)
            result = await driver.sync(transport, store, mac, timezone_name=tz_name)
        stats = repo.ingest_scale_sync_result(result)
        print(
            f"Scale {mac} synced: battery={result.battery_pct}% | "
            f"inserted={stats['inserted']} dup={stats['skipped_duplicate']} "
            f"unmapped={stats['skipped_unmapped']} watermark={stats['skipped_watermark']}"
        )
        return 0

    if action == "inspect":
        mac = normalize_mac(args.mac)
        driver = get_scale_driver(args.driver)
        if driver is None:
            raise ValueError(f"Unknown scale driver: {args.driver}")
        async with await _connect_scale(mac, adapter=adapter) as client:
            transport = BleakScaleTransport(client)
            info = await driver.inspect(transport, store, mac, include_records=bool(args.records))
        print(
            f"Scale {info.device_mac} ({info.driver_id}) | unlock_ok={info.unlock_ok} | "
            f"battery={info.battery_pct}% | services={len(info.services)}"
        )
        if info.index_block:
            print(
                f"Index 0x01A0: ptrs={info.index_block.write_pointers} "
                f"unread={info.index_block.unread_counts}"
            )
        for sp in info.slot_profiles:
            print(
                f"  Slot {sp.slot_index}: birth_date={sp.birth_date} "
                f"sex={sp.sex} height_cm={sp.height_cm}"
            )
        if args.records:
            for slot_idx, recs in sorted(info.records_by_slot.items()):
                print(f"  Slot {slot_idx} records ({len(recs)}):")
                for r in recs:
                    print(
                        f"    {r.measured_at_iso} | {r.weight_kg:.2f} kg | "
                        f"BF={r.body_fat_pct}% | BMI={r.bmi}"
                    )
        return 0

    if action == "map-slot":
        mac = _resolve_scale_mac(repo, args.mac)
        if args.unbind:
            repo.upsert_scale_slot_mapping(mac, args.slot, user_id=None)
            print(f"Unbound slot {args.slot} on scale {mac}.")
            return 0
        user = repo.resolve_user(args.user)
        if user is None:
            raise ValueError(f"User profile not found: {args.user}")
        watermark: int | None = None
        if args.since:
            since_dt = dt.datetime.fromisoformat(args.since).replace(tzinfo=dt.UTC)
            watermark = int(since_dt.timestamp())
        repo.upsert_scale_slot_mapping(
            mac,
            args.slot,
            user_id=user.user_id,
            ignore_before_utc=watermark,
        )
        print(f"Mapped slot {args.slot} on {mac} -> {user.slug} (since={args.since or 'all'}).")
        return 0

    if action == "settings":
        mac = _resolve_scale_mac(repo, args.mac)
        if any(x is not None for x in (args.interval, args.cooldown, args.max_attempts)):
            kwargs: dict[str, Any] = {}
            if args.interval is not None:
                kwargs["sync_interval_minutes"] = args.interval
            if args.cooldown is not None:
                kwargs["post_data_cooldown_minutes"] = args.cooldown
            if args.max_attempts is not None:
                kwargs["max_daily_attempts"] = args.max_attempts
            updated = repo.update_scale_sync_settings(mac, **kwargs)
        else:
            updated = repo.get_scale_sync_settings(mac)
        print(
            f"Scale {mac} settings: interval={updated.sync_interval_minutes}m | "
            f"cooldown={updated.post_data_cooldown_minutes}m | "
            f"max_daily_attempts={updated.max_daily_attempts} | "
            f"attempts_today={updated.attempts_today_count}"
        )
        return 0

    if action == "push-profile":
        mac = _resolve_scale_mac(repo, args.mac)
        mappings = {m.slot_index: m for m in repo.get_scale_slot_mappings(mac)}
        m = mappings.get(args.slot)
        if m is None or m.user_id is None:
            raise ValueError(f"Slot {args.slot} on {mac} is not mapped to any user.")
        user = repo.get_user(m.user_id)
        if user is None:
            raise ValueError(f"Mapped user_id {m.user_id} not found.")
        desired_hash = compute_profile_sync_hash(user.birth_date, user.sex, user.height_cm)
        if getattr(args, "dry_run", False):
            status = "synced" if m.profile_synced_hash == desired_hash else "pending_scale_push"
            print(
                f"Slot {args.slot} ({user.slug}): status={status} | "
                f"birth_date={user.birth_date} sex={user.sex} height_cm={user.height_cm}"
            )
            return 0
        dev = repo.get_device(mac)
        driver = get_scale_driver((dev.driver_id if dev else None) or "omron_krd703t_wlp")
        if driver is None:
            raise ValueError("Scale driver not registered.")
        async with await _connect_scale(mac, adapter=adapter) as client:
            transport = BleakScaleTransport(client)
            await driver.push_profile(
                transport,
                args.slot,
                birth_date=user.birth_date,
                sex=user.sex,
                height_cm=user.height_cm,
            )
        repo.mark_scale_slot_profile_synced(mac, args.slot, desired_hash)
        print(
            f"Slot {args.slot} ({user.slug}): status=synced | "
            f"birth_date={user.birth_date} sex={user.sex} height_cm={user.height_cm}"
        )
        return 0

    raise ValueError(f"Unknown scale action: {action}")

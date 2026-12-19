"""`watchctl body tape {scan,listen,capture}` direct BLE smart tape commands."""

from __future__ import annotations

import argparse
import asyncio
import datetime as dt
import os
import select
import sys
import termios
import threading
import tty
from typing import Any

from bleak import BleakClient
from bleak.backends.characteristic import BleakGATTCharacteristic

from core.ble.discovery import resolve_ble_adapter
from core.ble.tape import (
    CHR_TAPE_NOTIFY_UUID,
    CHR_TAPE_WRITE_UUID,
    STANDARD_PART_KEYS,
    TapeLiveDebouncer,
    TapeLiveFrame,
    TapeSwitchPart,
    build_led_jump_command,
    build_online_init_command,
    build_unit_command,
    decode_frame,
    format_notification,
    resolve_renpho_tape,
    scan_renpho_tapes,
)
from core.config import DEFAULT_BLE_ADAPTER
from core.db.connection import build_engine
from core.db.repository import WatchRepository
from core.queries.schemas import TAPE_ALL_PART_KEYS, TapePresetEntry, resolve_profile_units
from core.queries.tape import query_tape_presets


def _fmt_length(value_cm: float, unit: str) -> str:
    if unit == "in":
        return f"{value_cm / 2.54:.2f} in"
    return f"{value_cm:.2f} cm"


def _parse_parts_arg(raw: str | None) -> list[str]:
    if not raw or not raw.strip():
        return list(STANDARD_PART_KEYS)
    tokens = [tok.strip().lower() for tok in raw.split(",") if tok.strip()]
    if tokens == ["all"]:
        return list(STANDARD_PART_KEYS)
    result: list[str] = []
    seen: set[str] = set()
    for tok in tokens:
        if tok not in TAPE_ALL_PART_KEYS:
            raise ValueError(f"Unknown part {tok!r}. Valid: all, {', '.join(TAPE_ALL_PART_KEYS)}")
        if tok not in seen:
            result.append(tok)
            seen.add(tok)
    if not result:
        raise ValueError("No valid body parts specified.")
    return result


def _wait_for_q_key(stop_flag: threading.Event) -> None:
    """Block until 'q'/'Q' is pressed on an interactive TTY or stop_flag is set."""
    fd = sys.stdin.fileno()
    old_attrs = termios.tcgetattr(fd)
    try:
        tty.setcbreak(fd)
        while not stop_flag.is_set():
            ready, _, _ = select.select([sys.stdin], [], [], 0.2)
            if ready:
                ch = sys.stdin.read(1)
                if ch.lower() == "q":
                    return
    finally:
        termios.tcsetattr(fd, termios.TCSADRAIN, old_attrs)


def _read_capture_key(stop_flag: threading.Event, out_queue: asyncio.Queue[str], loop: Any) -> None:
    """Read single-key controls during interactive capture (Enter/s/q/c)."""
    fd = sys.stdin.fileno()
    old_attrs = termios.tcgetattr(fd)
    try:
        tty.setcbreak(fd)
        while not stop_flag.is_set():
            ready, _, _ = select.select([sys.stdin], [], [], 0.2)
            if ready:
                ch = sys.stdin.read(1)
                if ch in ("\r", "\n"):
                    loop.call_soon_threadsafe(out_queue.put_nowait, "accept")
                elif ch.lower() == "s":
                    loop.call_soon_threadsafe(out_queue.put_nowait, "skip")
                elif ch.lower() == "q":
                    loop.call_soon_threadsafe(out_queue.put_nowait, "quit")
                    return
                elif ch.lower() == "c":
                    loop.call_soon_threadsafe(out_queue.put_nowait, "cancel")
                    return
    finally:
        termios.tcsetattr(fd, termios.TCSADRAIN, old_attrs)


async def _connect_kwargs(
    adapter: str | None,
    timeout: float = 15.0,
) -> dict[str, Any]:
    resolved_adapter = await resolve_ble_adapter(adapter)
    kwargs: dict[str, Any] = {"timeout": timeout}
    if resolved_adapter is not None:
        kwargs["adapter"] = resolved_adapter
    return kwargs


async def cmd_tape_scan(args: argparse.Namespace) -> int:
    adapter = getattr(args, "adapter", DEFAULT_BLE_ADAPTER)
    print(f"Scanning BLE for {args.timeout:.1f}s...")
    hits = await scan_renpho_tapes(
        timeout=args.timeout,
        show_all=bool(args.all),
        adapter=adapter,
    )
    if not hits:
        print("No Renpho smart tape devices found.")
        return 1
    for h in hits:
        tag = "[RENPHO-TAPE]" if h.is_renpho_tape else "[OTHER]"
        name = h.device.name or h.adv.local_name or "<unnamed>"
        mac_str = f" mac={h.mfg_mac}" if h.mfg_mac else ""
        rev_str = ""
        if h.parsed and (
            h.parsed.hardware_version is not None or h.parsed.firmware_version is not None
        ):
            rev_str = f" hw={h.parsed.hardware_version} fw={h.parsed.firmware_version}"
        print(f"{tag} {h.device.address} | name={name!r} | rssi={h.adv.rssi}{mac_str}{rev_str}")
    return 0


async def cmd_tape_listen(args: argparse.Namespace) -> int:
    adapter = getattr(args, "adapter", DEFAULT_BLE_ADAPTER)
    address = args.address or os.environ.get("RENPHO_TAPE_ADDRESS")
    dev, mfg_mac = await resolve_renpho_tape(
        address=address,
        name=args.name,
        timeout=args.scan_timeout,
        adapter=adapter,
    )
    print(f"Connecting to {dev.address} ({dev.name or 'R-Y002'})...")
    conn_kwargs = await _connect_kwargs(adapter, timeout=15.0)
    last_line: str | None = None
    suppressed = 0
    disconnected_event = asyncio.Event()

    async with BleakClient(
        dev,
        disconnected_callback=lambda _c: disconnected_event.set(),
        **conn_kwargs,
    ) as client:
        label = f"{dev.address}" + (f" (mac={mfg_mac})" if mfg_mac else "")
        print(f"Connected to {label}. Subscribing to {CHR_TAPE_NOTIFY_UUID}...")

        def on_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            nonlocal last_line, suppressed
            raw = bytes(data)
            decoded_obj = decode_frame(raw)
            if isinstance(decoded_obj, TapeLiveFrame) and not args.verbose:
                unit_lbl = "in" if decoded_obj.unit_flag == 2 else "cm"
                mode_lbl = "circ" if decoded_obj.mode == 1 else "linear"
                line = (
                    f"{decoded_obj.part_key or 'none':<12s} | "
                    f"{_fmt_length(decoded_obj.value_cm, unit_lbl):>10s} | "
                    f"{mode_lbl:<6s} | action={decoded_obj.action} | bat={decoded_obj.battery_flag}"
                )
            else:
                line = format_notification(raw)

            if not args.verbose and line == last_line:
                suppressed += 1
                return
            if suppressed > 0:
                print(f"  (... repeated {suppressed}x)")
                suppressed = 0
            ts = dt.datetime.now().strftime("%H:%M:%S.%f")[:-3]
            print(f"[{ts}] {line}")
            last_line = line

        await client.start_notify(CHR_TAPE_NOTIFY_UUID, on_notify)

        if args.init:
            await client.write_gatt_char(
                CHR_TAPE_WRITE_UUID, build_online_init_command(), response=True
            )
        if args.unit:
            await client.write_gatt_char(
                CHR_TAPE_WRITE_UUID, build_unit_command(args.unit), response=True
            )

        print("Listening... (Pull tape or press buttons; press Q or Ctrl+C to exit)")

        stop_flag = threading.Event()
        wait_tasks: list[asyncio.Task[Any]] = [
            asyncio.create_task(disconnected_event.wait()),
        ]
        if args.duration is not None and args.duration > 0:
            wait_tasks.append(asyncio.create_task(asyncio.sleep(args.duration)))
        if sys.stdin.isatty():
            wait_tasks.append(asyncio.create_task(asyncio.to_thread(_wait_for_q_key, stop_flag)))

        try:
            _done, pending = await asyncio.wait(wait_tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in pending:
                task.cancel()
        finally:
            stop_flag.set()

        if suppressed > 0:
            print(f"  (... repeated {suppressed}x)")
        if client.is_connected:
            await client.stop_notify(CHR_TAPE_NOTIFY_UUID)
    return 0


async def _send_led_jump(client: BleakClient, part_key: str) -> None:
    pkt = build_led_jump_command(part_key)
    if pkt is not None and client.is_connected:
        await client.write_gatt_char(CHR_TAPE_WRITE_UUID, pkt, response=True)


def _resolve_preset(
    presets: list[TapePresetEntry],
    identifier: str,
) -> TapePresetEntry:
    """Resolve a tape preset by numeric preset_id or case-insensitive name."""
    raw = identifier.strip()
    if not raw:
        raise ValueError("Preset identifier cannot be empty.")
    if raw.isdigit():
        pid = int(raw)
        for p in presets:
            if p.preset_id == pid:
                return p
    low = raw.lower()
    for p in presets:
        if p.name.strip().lower() == low:
            return p
    available = ", ".join(f"#{p.preset_id} {p.name!r}" for p in presets) or "none"
    raise ValueError(f"Tape preset {identifier!r} not found. Available: {available}")


async def cmd_tape_preset(args: argparse.Namespace) -> int:
    engine = build_engine(
        db_path=getattr(args, "db", None),
        db_url=getattr(args, "db_url", None),
    )
    repo = WatchRepository(engine)
    user = repo.resolve_user(getattr(args, "user", None))
    if user is None:
        raise ValueError("No matching user profile found. Create one or pass --user.")

    action = args.preset_action
    if action == "list":
        with repo.session() as sess:
            presets = query_tape_presets(sess, user.user_id)
        if not presets:
            print(f"No tape presets found for {user.slug}.")
            return 0
        for p in presets:
            parts_s = ", ".join(p.part_keys)
            print(f"#{p.preset_id:<4d} {p.name}  [order={p.sort_order}]  {parts_s}")
        return 0

    if action == "add":
        name = args.name.strip()
        if not name:
            raise ValueError("Preset name cannot be empty.")
        part_keys = _parse_parts_arg(args.parts)
        with repo.session() as sess:
            existing = query_tape_presets(sess, user.user_id)
        sort_order = (
            args.sort_order
            if args.sort_order is not None
            else (max((p.sort_order for p in existing), default=-1) + 1)
        )
        row = repo.upsert_tape_preset(
            user_id=user.user_id,
            name=name,
            part_keys=part_keys,
            sort_order=sort_order,
        )
        print(
            f"Saved tape preset #{row.preset_id}: {row.name} "
            f"[order={row.sort_order}] ({', '.join(part_keys)})"
        )
        return 0

    if action == "delete":
        with repo.session() as sess:
            presets = query_tape_presets(sess, user.user_id)
        target = _resolve_preset(presets, args.preset)
        ok = repo.delete_tape_preset(target.preset_id, user_id=user.user_id)
        if not ok:
            print(f"Tape preset #{target.preset_id} not found for this profile.", file=sys.stderr)
            return 1
        print(f"Deleted tape preset #{target.preset_id}: {target.name}.")
        return 0

    raise ValueError(f"Unknown preset action: {action}")


async def cmd_tape_capture(args: argparse.Namespace) -> int:
    adapter = getattr(args, "adapter", DEFAULT_BLE_ADAPTER)

    engine = build_engine(
        db_path=getattr(args, "db", None),
        db_url=getattr(args, "db_url", None),
    )
    repo = WatchRepository(engine)
    user = repo.resolve_user(getattr(args, "user", None))
    if user is None:
        raise ValueError("No matching user profile found. Create one or pass --user.")

    preset_name: str | None = None
    if getattr(args, "preset", None) and getattr(args, "parts", None):
        raise ValueError("Specify either --preset or --parts, not both.")
    if getattr(args, "preset", None):
        with repo.session() as sess:
            presets = query_tape_presets(sess, user.user_id)
        chosen = _resolve_preset(presets, args.preset)
        parts_order = [k for k in chosen.part_keys if k in TAPE_ALL_PART_KEYS]
        if not parts_order:
            raise ValueError(f"Tape preset {chosen.name!r} has no valid body parts.")
        preset_name = chosen.name
    else:
        parts_order = _parse_parts_arg(args.parts)
    _, _, profile_tape_unit = resolve_profile_units(
        user.unit_system,
        user.weight_unit,
        user.height_unit,
        user.tape_unit,
    )
    display_unit = args.unit or profile_tape_unit
    local_date = dt.date.fromisoformat(args.date or dt.date.today().isoformat()).isoformat()

    address = args.address or os.environ.get("RENPHO_TAPE_ADDRESS")
    dev, mfg_mac = await resolve_renpho_tape(
        address=address,
        name=args.name,
        timeout=args.scan_timeout,
        adapter=adapter,
    )
    source_mac = mfg_mac or dev.address

    preset_label = f", preset={preset_name!r}" if preset_name else ""
    print(
        f"Starting guided tape capture for {user.slug} ({local_date}, {len(parts_order)} parts"
        f"{preset_label}, unit={display_unit}{', DRY RUN' if args.dry_run else ''})..."
    )
    print(f"Connecting to {dev.address} ({dev.name or 'R-Y002'})...")

    conn_kwargs = await _connect_kwargs(adapter, timeout=15.0)
    debouncer = TapeLiveDebouncer()
    captured: dict[str, float] = {}
    active_idx = 0
    latest_value_cm: float | None = None
    event_queue: asyncio.Queue[str] = asyncio.Queue()
    disconnected_event = asyncio.Event()
    cancelled = False

    def _active_part() -> str | None:
        if 0 <= active_idx < len(parts_order):
            return parts_order[active_idx]
        return None

    async def _advance_to_next(client: BleakClient) -> bool:
        nonlocal active_idx
        for i in range(len(parts_order)):
            cand_idx = (active_idx + 1 + i) % len(parts_order)
            if parts_order[cand_idx] not in captured:
                active_idx = cand_idx
                nxt = parts_order[active_idx]
                print(
                    f"Next [{len(captured) + 1}/{len(parts_order)}]: {nxt} "
                    "(pull tape & press Save on tape, or Enter=accept, s=skip, q=save&quit)"
                )
                await _send_led_jump(client, nxt)
                return True
        return False

    loop = asyncio.get_running_loop()

    async with BleakClient(
        dev,
        disconnected_callback=lambda _c: disconnected_event.set(),
        **conn_kwargs,
    ) as client:

        def on_notify(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            nonlocal latest_value_cm
            decoded = decode_frame(bytes(data))
            if isinstance(decoded, TapeSwitchPart) and decoded.part_key in parts_order:
                event_queue.put_nowait(f"switch:{decoded.part_key}")
                return
            if not isinstance(decoded, TapeLiveFrame):
                return
            if decoded.action == 0:
                latest_value_cm = decoded.value_cm
            trigger = debouncer.on_live_frame(decoded)
            if trigger is None:
                return
            if trigger[0] == "save_all":
                event_queue.put_nowait("save_all")
            elif trigger[0] == "save_part":
                _, part_key, val_cm = trigger
                if val_cm > 0:
                    target = part_key if (part_key in parts_order) else _active_part()
                    if target is not None:
                        event_queue.put_nowait(f"save:{target}:{val_cm:.2f}")

        await client.start_notify(CHR_TAPE_NOTIFY_UUID, on_notify)
        await client.write_gatt_char(
            CHR_TAPE_WRITE_UUID, build_online_init_command(), response=True
        )
        if args.unit:
            await client.write_gatt_char(
                CHR_TAPE_WRITE_UUID, build_unit_command(args.unit), response=True
            )

        first = _active_part()
        if first is not None:
            print(
                f"Active [1/{len(parts_order)}]: {first} "
                "(pull tape & press Save on tape, or Enter=accept, s=skip, q=save&quit, c=cancel)"
            )
            await _send_led_jump(client, first)

        stop_flag = threading.Event()
        if sys.stdin.isatty():
            threading.Thread(
                target=_read_capture_key,
                args=(stop_flag, event_queue, loop),
                daemon=True,
            ).start()

        deadline = loop.time() + args.timeout if (args.timeout and args.timeout > 0) else None
        try:
            while len(captured) < len(parts_order):
                if disconnected_event.is_set():
                    print("\nDevice disconnected.")
                    break
                wait_s = 0.5
                if deadline is not None:
                    remaining = deadline - loop.time()
                    if remaining <= 0:
                        print("\nCapture timeout reached.")
                        break
                    wait_s = min(wait_s, remaining)
                try:
                    ev = await asyncio.wait_for(event_queue.get(), timeout=wait_s)
                except TimeoutError:
                    continue

                if ev == "cancel":
                    cancelled = True
                    print("\nCapture cancelled; nothing saved.")
                    break
                if ev in ("quit", "save_all"):
                    reason = "Save All pressed on tape" if ev == "save_all" else "Q pressed"
                    print(f"\nFinishing capture ({reason}).")
                    break
                if ev == "skip":
                    print(f"Skipped {_active_part()}.")
                    if not await _advance_to_next(client):
                        break
                elif ev == "accept":
                    cur = _active_part()
                    if cur is not None and latest_value_cm and latest_value_cm > 0:
                        captured[cur] = round(latest_value_cm, 2)
                        print(f"  Recorded {cur} = {_fmt_length(captured[cur], display_unit)}")
                        if not await _advance_to_next(client):
                            break
                    else:
                        print("  No positive live reading yet.")
                elif ev.startswith("switch:"):
                    switched = ev.split(":", 1)[1]
                    active_idx = parts_order.index(switched)
                    print(f"Tape switched to: {switched}")
                elif ev.startswith("save:"):
                    _, part_key, val_s = ev.split(":", 2)
                    val_cm = round(float(val_s), 2)
                    captured[part_key] = val_cm
                    active_idx = parts_order.index(part_key)
                    print(f"  Recorded {part_key} = {_fmt_length(val_cm, display_unit)}")
                    if len(captured) < len(parts_order):
                        await _advance_to_next(client)
        finally:
            stop_flag.set()
            if client.is_connected:
                await client.stop_notify(CHR_TAPE_NOTIFY_UUID)

    if cancelled:
        return 0
    if not captured:
        print("No measurements captured; nothing saved.")
        return 1

    if args.dry_run:
        summary = ", ".join(f"{k}={_fmt_length(v, display_unit)}" for k, v in captured.items())
        print(f"DRY RUN — would save {len(captured)} parts for {user.slug}: {summary}")
        return 0

    sess_row, meas_rows = repo.create_body_measurement_session(
        user_id=user.user_id,
        local_date=local_date,
        parts=captured,
        source="ble_tape_measure",
        source_device_mac=source_mac,
        notes=args.notes or "",
    )
    print(
        f"Saved BLE tape session #{sess_row.session_id}: "
        f"{sess_row.local_date} ({len(meas_rows)} parts, source=ble_tape_measure, mac={source_mac})"
    )
    return 0


def register_tape_ble_subparsers(
    bt_sub: argparse._SubParsersAction[argparse.ArgumentParser],
) -> None:
    """Attach `scan`, `listen`, and `capture` subcommands under `watchctl body tape`."""
    p_scan = bt_sub.add_parser("scan", help="Scan for nearby Renpho R-Y002 / ES-Tape devices")
    p_scan.add_argument("--timeout", type=float, default=8.0, help="Scan duration in seconds")
    p_scan.add_argument("--all", action="store_true", help="Include non-Renpho BLE devices")

    p_list = bt_sub.add_parser("listen", help="Stream live tape pulls from R-Y002 over BLE")
    p_list.add_argument("--address", help="BLE MAC or CoreBluetooth UUID (or RENPHO_TAPE_ADDRESS)")
    p_list.add_argument("--name", default=None, help="Advertised name substring (e.g. R-Y002)")
    p_list.add_argument("--scan-timeout", type=float, default=8.0)
    p_list.add_argument("--init", action="store_true", help="Send 0x9A init after subscribing")
    p_list.add_argument("--unit", choices=["cm", "in"], default=None, help="Switch tape unit")
    p_list.add_argument("--verbose", action="store_true", help="Print raw/repeated frames")
    p_list.add_argument("--duration", type=float, default=None, help="Auto-stop after N seconds")

    p_cap = bt_sub.add_parser(
        "capture",
        help="Guided BLE tape capture directly into body_measurements",
    )
    p_cap.add_argument("--address", help="BLE MAC or CoreBluetooth UUID (or RENPHO_TAPE_ADDRESS)")
    p_cap.add_argument("--name", default=None, help="Advertised name substring (e.g. R-Y002)")
    p_cap.add_argument("--scan-timeout", type=float, default=8.0)
    p_cap.add_argument(
        "--preset",
        default=None,
        help="Saved preset name or ID from body_tape_presets (preserves exact order)",
    )
    p_cap.add_argument(
        "--parts",
        default=None,
        help="Comma-separated body parts to capture (default: all 12 standard parts)",
    )
    p_cap.add_argument("--unit", choices=["cm", "in"], default=None, help="Display/tape unit")
    p_cap.add_argument("--date", default=None, help="Session date YYYY-MM-DD (default: today)")
    p_cap.add_argument("--notes", default="", help="Optional session notes")
    p_cap.add_argument("--timeout", type=float, default=None, help="Optional max capture seconds")
    p_cap.add_argument(
        "--dry-run",
        action="store_true",
        help="Capture and display measurements without writing to the database",
    )

    p_preset = bt_sub.add_parser("preset", help="List, add, or delete saved tape capture presets")
    preset_sub = p_preset.add_subparsers(dest="preset_action", required=True)
    preset_sub.add_parser("list", help="List saved tape presets for the active profile")
    p_pr_add = preset_sub.add_parser("add", help="Create a new ordered tape capture preset")
    p_pr_add.add_argument("--name", required=True, help="Preset name (e.g. 'Arm Day')")
    p_pr_add.add_argument(
        "--parts",
        required=True,
        help="Ordered comma-separated body part keys (e.g. right_arm,left_arm,chest)",
    )
    p_pr_add.add_argument("--sort-order", type=int, default=None, help="Optional display order")
    p_pr_del = preset_sub.add_parser("delete", help="Delete a tape preset by ID or name")
    p_pr_del.add_argument("preset", help="Preset ID or name")
